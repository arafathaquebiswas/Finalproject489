"""Meetings: buyer requests, seller accepts, conflicts are shown, outcome and next
action are saved to the buyer, and reminders are sent once."""

import datetime as dt

from django.utils import timezone

from crm.meetings import send_reminders
from crm.models import BuyerAccount, BuyerNote
from notify.models import Category, Notification

from .helpers import api


def at(hours, minutes=0):
    base = (timezone.now() + dt.timedelta(days=2)).replace(minute=0, second=0, microsecond=0)
    return (base + dt.timedelta(hours=hours, minutes=minutes)).isoformat()


def test_request_accept_conflict_and_outcome(world):
    w = world
    cust, seller = api(w.cust_both), api(w.seller_a1)
    r = cust.post("/api/v1/meetings/", {"business": w.a.id, "title": "Sample review", "starts_at": at(10), "ends_at": at(11), "timezone": "Asia/Dhaka", "agenda": "Polo samples"}, format="json")
    assert r.status_code == 201, r.content
    m = r.json()
    assert m["status"] == "REQUESTED" and m["organiser"]["username"] == "seller_a1"
    assert Notification.objects.filter(recipient=w.seller_a1, category=Category.MEETINGS).exists()

    r = seller.post(f"/api/v1/meetings/{m['id']}/accept/", {"version": m["version"]}, format="json")
    assert r.status_code == 200, r.content
    m = r.json()
    assert m["status"] == "BOOKED"

    account = BuyerAccount.objects.get(business=w.a, buyer=w.buyer_a)
    clash = {"buyer_account": account.id, "title": "Lumen call", "starts_at": at(10, 30), "ends_at": at(11, 30), "timezone": "Asia/Dhaka"}
    r = seller.post("/api/v1/meetings/", clash, format="json")
    assert r.status_code == 409
    assert r.json()["conflicts"]
    r = seller.post("/api/v1/meetings/", dict(clash, allow_conflicts=True), format="json")
    assert r.status_code == 201

    # A stale version is refused.
    assert seller.post(f"/api/v1/meetings/{m['id']}/reschedule/", {"version": 1, "starts_at": at(14), "ends_at": at(15)}, format="json").status_code == 409

    r = seller.post(f"/api/v1/meetings/{m['id']}/complete/", {
        "version": m["version"], "outcome": "Approved navy sample", "next_action": "Send costing", "next_action_date": (dt.date.today() + dt.timedelta(days=5)).isoformat(),
    }, format="json")
    assert r.status_code == 200, r.content
    assert r.json()["status"] == "COMPLETED" and r.json()["next_action"] == "Send costing"
    assert BuyerNote.objects.filter(buyer=w.buyer_both, meeting_id=m["id"]).exists()


def test_reminder_sent_once(world):
    w = world
    account = BuyerAccount.objects.get(business=w.a, buyer=w.buyer_both)
    starts = timezone.now() + dt.timedelta(minutes=20)
    r = api(w.seller_a1).post("/api/v1/meetings/", {
        "buyer_account": account.id, "title": "Quick sync", "starts_at": starts.isoformat(), "ends_at": (starts + dt.timedelta(minutes=30)).isoformat(),
        "timezone": "Asia/Dhaka", "reminder_minutes": 30,
    }, format="json")
    assert r.status_code == 201, r.content
    assert send_reminders() == 1
    assert send_reminders() == 0
    assert Notification.objects.filter(recipient=w.cust_both, title__startswith="Reminder").count() == 1


def test_invited_people_answer_a_booked_meeting_and_only_the_seller_moves_it(world):
    w = world
    account = BuyerAccount.objects.get(business=w.a, buyer=w.buyer_both)
    r = api(w.seller_a1).post("/api/v1/meetings/", {
        "buyer_account": account.id, "title": "Samples", "starts_at": at(12), "ends_at": at(13), "participants": [w.holder_a.id],
    }, format="json")
    assert r.status_code == 201, r.content
    m = r.json()
    answers = {p["user"]["username"]: p["response"] for p in m["participants"]}
    assert answers == {"seller_a1": "ACCEPTED", "holder_a": "PENDING", "cust_both": "PENDING"}

    # The invited colleague and the buyer each answer; the organiser hears about it once.
    r = api(w.holder_a).post(f"/api/v1/meetings/{m['id']}/respond/", {"version": m["version"], "response": "accepted"}, format="json")
    assert r.status_code == 200, r.content
    r = api(w.cust_both).post(f"/api/v1/meetings/{m['id']}/respond/", {"response": "DECLINED"}, format="json")
    assert r.status_code == 200, r.content
    after = r.json()
    assert {p["user"]["username"]: p["response"] for p in after["participants"]}["holder_a"] == "ACCEPTED"
    assert {p["user"]["username"]: p["response"] for p in after["participants"]}["cust_both"] == "DECLINED"
    assert after["status"] == "BOOKED" and after["version"] == m["version"]
    assert Notification.objects.filter(recipient=w.seller_a1, title__endswith="can't attend").count() == 1
    api(w.cust_both).post(f"/api/v1/meetings/{m['id']}/respond/", {"response": "DECLINED"}, format="json")
    assert Notification.objects.filter(recipient=w.seller_a1, title__endswith="can't attend").count() == 1

    # A nonsense answer, someone not invited, and a buyer moving the time are refused.
    assert api(w.holder_a).post(f"/api/v1/meetings/{m['id']}/respond/", {"response": "MAYBE"}, format="json").status_code == 400
    assert api(w.ops_a).post(f"/api/v1/meetings/{m['id']}/respond/", {"response": "ACCEPTED"}, format="json").status_code in (403, 404)
    move = {"starts_at": at(14), "ends_at": at(15)}
    assert api(w.cust_both).post(f"/api/v1/meetings/{m['id']}/reschedule/", move, format="json").status_code == 403
    assert api(w.seller_a1).post(f"/api/v1/meetings/{m['id']}/reschedule/", move, format="json").status_code == 200
    # Saving the time it already has is refused, so nobody is told it moved.
    moved = Notification.objects.filter(recipient=w.holder_a, title="Meeting moved to a new time").count()
    assert api(w.seller_a1).post(f"/api/v1/meetings/{m['id']}/reschedule/", move, format="json").status_code == 400
    assert Notification.objects.filter(recipient=w.holder_a, title="Meeting moved to a new time").count() == moved == 1

    # Once it is over, answers are closed.
    api(w.seller_a1).post(f"/api/v1/meetings/{m['id']}/cancel/", {"reason": "Moved online"}, format="json")
    assert api(w.holder_a).post(f"/api/v1/meetings/{m['id']}/respond/", {"response": "DECLINED"}, format="json").status_code == 400


def test_meetings_are_private_to_their_business(world):
    w = world
    account = BuyerAccount.objects.get(business=w.a, buyer=w.buyer_both)
    mid = api(w.seller_a1).post("/api/v1/meetings/", {"buyer_account": account.id, "title": "A only", "starts_at": at(16), "ends_at": at(17)}, format="json").json()["id"]
    assert api(w.seller_b).get(f"/api/v1/meetings/{mid}/").status_code == 404
    assert api(w.cust_a).get(f"/api/v1/meetings/{mid}/").status_code == 404
    assert api(w.cust_both).get(f"/api/v1/meetings/{mid}/").status_code == 200
