"""Notifications: stored before delivery, never duplicated, push failures and denied
push permission leave the in-app inbox intact."""

import datetime as dt

from django.utils import timezone

from notify.models import Category, Device, Notification, NotificationEvent, PushDelivery
from notify.push import process_push
from notify.service import publish

from .helpers import api, confirm, place_order


def _publish(w, key="test:1"):
    return publish(
        key=key, company=w.company, business=w.a, category=Category.ORDERS, title="New order", body="10 polos",
        target_type="order", target_id=1, recipients=[w.seller_a1.id, w.seller_a2.id],
    )


def test_publishing_twice_creates_nothing_new(world):
    w = world
    _publish(w)
    _publish(w)
    assert NotificationEvent.objects.filter(key="test:1").count() == 1
    assert Notification.objects.filter(event__key="test:1").count() == 2


def test_push_failure_keeps_inbox_and_retries_without_duplicates(world):
    w = world
    Device.objects.create(user=w.seller_a1, token="device-token-1")
    _publish(w)
    delivery = PushDelivery.objects.get()
    calls = []

    def flaky(token, notification):
        calls.append(notification.id)
        if len(calls) == 1:
            raise ConnectionError("network down")
        return True, "", False

    now = timezone.now()
    assert process_push(sender=flaky, now=now)["retry"] == 1
    assert process_push(sender=flaky, now=now)["retry"] == 0  # not due yet: no second attempt
    later = now + dt.timedelta(minutes=5)
    assert process_push(sender=flaky, now=later)["sent"] == 1
    assert process_push(sender=flaky, now=later + dt.timedelta(hours=1)) == {"sent": 0, "failed": 0, "retry": 0, "skipped": 0}
    delivery.refresh_from_db()
    assert delivery.status == "SENT" and delivery.attempts == 2
    assert len(calls) == 2
    inbox = api(w.seller_a1).get("/api/v1/notifications/").json()
    assert inbox["unread_count"] == 1


def test_permanent_push_failure_and_unconfigured_push(world):
    w = world
    Device.objects.create(user=w.seller_a1, token="bad-token")
    _publish(w, "test:2")
    assert process_push(sender=lambda t, n: (False, "UNREGISTERED", True))["failed"] == 1
    _publish(w, "test:3")
    # Without FCM settings the delivery is skipped; the alert stays in the inbox.
    assert process_push()["skipped"] == 1
    assert api(w.seller_a1).get("/api/v1/notifications/").json()["unread_count"] == 2


def test_denied_push_permission_still_has_an_inbox(world):
    w = world
    # No device registered (the user refused notification permission on the phone).
    order = place_order(w.cust_both, w.a, w.polo, 10, "450")
    confirm(w.seller_a1, order["id"])
    inbox = api(w.cust_both).get("/api/v1/notifications/").json()
    assert inbox["unread_count"] == 1
    item = inbox["results"][0]
    assert (item["category"], item["target_type"], item["target_id"]) == ("DECISIONS", "order", str(order["id"]))
    # The alert opens a record the user is allowed to see.
    assert api(w.cust_both).get(f"/api/v1/orders/{item['target_id']}/").status_code == 200
    assert not PushDelivery.objects.exists()


def test_preferences_and_mark_read(world):
    w = world
    client = api(w.seller_a1)
    _publish(w)
    r = client.put("/api/v1/notifications/preferences/", {"preferences": [{"category": "ORDERS", "inbox_enabled": False, "push_enabled": False}]}, format="json")
    assert next(p for p in r.json() if p["category"] == "ORDERS")["inbox_enabled"] is False
    assert client.get("/api/v1/notifications/").json()["unread_count"] == 0
    client.put("/api/v1/notifications/preferences/", {"preferences": [{"category": "ORDERS", "inbox_enabled": True}]}, format="json")
    assert client.get("/api/v1/notifications/").json()["unread_count"] == 1
    assert client.post("/api/v1/notifications/read/", {"all": True}, format="json").json()["updated"] == 1
    assert client.get("/api/v1/notifications/").json()["unread_count"] == 0
