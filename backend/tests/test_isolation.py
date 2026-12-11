"""Acceptance: isolation between businesses A and B.

A seller in A cannot read B's finance, export B's sheets, join B's rooms or get B's
files. A customer of both businesses sees only their own transactions. The Main
Boss's totals equal the sum of the businesses.
"""

import io

from openpyxl import Workbook

from comms.models import Thread
from core.access import Cap, has_cap
from core.models import Membership, Role

from .helpers import api, confirm, place_order


def _xlsx(rows, name="sheet.xlsx"):
    wb = Workbook()
    ws = wb.active
    for r in rows:
        ws.append(r)
    buf = io.BytesIO()
    wb.save(buf)
    buf.seek(0)
    buf.name = name
    return buf


def test_seller_in_a_cannot_reach_b_records(world):
    w = world
    seller = api(w.seller_a1)
    # Finance of B: not visible, and asking for it is refused.
    assert seller.get(f"/api/v1/finance/summary/?business={w.b.id}").status_code == 404
    assert seller.get(f"/api/v1/finance/summary/?business={w.a.id}").status_code == 403  # sellers have no finance in A either
    assert seller.get(f"/api/v1/dashboard/summary/?business={w.b.id}").status_code == 404
    assert seller.get(f"/api/v1/exports/dashboard.xlsx?business={w.b.id}").status_code == 404
    assert seller.get(f"/api/v1/cashbook/?business={w.b.id}").status_code == 404

    # B's uploaded sheet: not listed, not readable, not exportable, its file not downloadable.
    holder_b = api(w.holder_b)
    up = holder_b.post("/api/v1/datasets/", {"business": w.b.id, "file": _xlsx([["Date", "Amount"], ["2026-01-05", 10]])}, format="multipart")
    assert up.status_code == 201, up.content
    ds = up.json()
    assert seller.get(f"/api/v1/datasets/{ds['id']}/").status_code == 404
    assert seller.get(f"/api/v1/datasets/{ds['id']}/export.xlsx").status_code == 404
    assert seller.get(f"/api/v1/files/{ds['file']['id']}/").status_code == 404
    assert all(d["id"] != ds["id"] for d in seller.get("/api/v1/datasets/").json())

    # B's conversation and its call: not visible and no call token.
    order_b = place_order(w.cust_both, w.b, w.denim, 10, "1200")
    thread = api(w.seller_b).post(f"/api/v1/orders/{order_b['id']}/thread/").json()
    assert seller.get(f"/api/v1/threads/{thread['id']}/").status_code == 404
    assert seller.post(f"/api/v1/threads/{thread['id']}/messages/", {"body": "hi"}, format="json").status_code == 404
    call = api(w.seller_b).post("/api/v1/calls/", {"thread": thread["id"], "kind": "AUDIO"}, format="json")
    assert call.status_code == 201, call.content
    call_id = call.json()["id"]
    assert seller.post(f"/api/v1/calls/{call_id}/accept/").status_code == 404
    assert seller.post(f"/api/v1/calls/{call_id}/token/").status_code == 404
    assert seller.post("/api/v1/calls/", {"thread": thread["id"]}, format="json").status_code == 404

    # B's orders and order files.
    assert seller.get(f"/api/v1/orders/{order_b['id']}/").status_code == 404
    assert all(o["business"]["id"] == w.a.id for o in seller.get("/api/v1/orders/").json())


def test_customer_of_both_sees_only_own_transactions(world):
    w = world
    mine_a = place_order(w.cust_both, w.a, w.polo, 5, "450")
    mine_b = place_order(w.cust_both, w.b, w.denim, 3, "1200")
    other = place_order(w.cust_a, w.a, w.polo, 7, "450")
    cust = api(w.cust_both)
    ids = {o["id"] for o in cust.get("/api/v1/orders/").json()}
    assert ids == {mine_a["id"], mine_b["id"]}
    assert cust.get(f"/api/v1/orders/{other['id']}/").status_code == 404
    # A customer has no staff data at all.
    assert cust.get("/api/v1/finance/summary/").status_code in (403, 404) or cust.get("/api/v1/finance/summary/").json()["businesses"] == []
    assert cust.get("/api/v1/dashboard/summary/").status_code == 403
    assert cust.get("/api/v1/buyers/").status_code == 403
    assert cust.get("/api/v1/hazards/").status_code == 403
    # Conversations: only the buyer's own.
    t_other = api(w.seller_a2).post(f"/api/v1/orders/{other['id']}/thread/").json()
    assert cust.get(f"/api/v1/threads/{t_other['id']}/").status_code == 404
    assert all(t["buyer"]["id"] == w.buyer_both.id for t in cust.get("/api/v1/threads/").json()["results"])


def test_boss_totals_reconcile_with_businesses(world):
    w = world
    for biz, holder in ((w.a, w.holder_a), (w.b, w.holder_b)):
        r = api(holder).post("/api/v1/expenses/", {"business": biz.id, "amount": "1000.50" if biz == w.a else "250.25", "category": "Rent"}, format="json")
        assert r.status_code == 201, r.content
    s = api(w.boss).get("/api/v1/dashboard/summary/").json()
    assert s["company_wide"] is True
    per = {b["id"]: b["figures"] for b in s["businesses"]}
    assert set(per) == {w.a.id, w.b.id}
    assert s["totals"]["operating_expenses"] == "1250.75"
    assert str(sum(float(per[b]["operating_expenses"]) for b in per)) == "1250.75"
    # A holder of A sees only A.
    h = api(w.holder_a).get("/api/v1/dashboard/summary/").json()
    assert [b["id"] for b in h["businesses"]] == [w.a.id]
    assert h["totals"]["operating_expenses"] == "1000.50"


def test_only_authorised_management_grants_roles(world):
    w = world
    # A seller cannot grant roles; a holder cannot create another holder; the boss can.
    r = api(w.seller_a1).post("/api/v1/staff/", {"business": w.a.id, "username": "newbie", "role": "SELLER"}, format="json")
    assert r.status_code == 403
    r = api(w.holder_a).post("/api/v1/staff/", {"business": w.a.id, "username": "newholder", "role": "HOLDER"}, format="json")
    assert r.status_code == 403
    r = api(w.holder_a).post("/api/v1/staff/", {"business": w.b.id, "username": "intruder", "role": "SELLER"}, format="json")
    assert r.status_code == 404
    r = api(w.holder_a).post("/api/v1/staff/", {"business": w.a.id, "username": "newseller", "role": "SELLER", "display_name": "New"}, format="json")
    assert r.status_code == 201, r.content
    assert "temporary_password" in r.json()
    assert Membership.objects.filter(user__username="newseller", business=w.a, role=Role.SELLER).exists()


def test_revoked_member_loses_access_immediately(world):
    w = world
    order = place_order(w.cust_both, w.a, w.polo, 5, "450")
    thread = api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/thread/").json()
    seller2 = api(w.seller_a2)
    assert seller2.get(f"/api/v1/threads/{thread['id']}/").status_code == 200
    Membership.objects.filter(user=w.seller_a2).update(is_active=False)
    seller2 = api(w.seller_a2)
    assert seller2.get(f"/api/v1/threads/{thread['id']}/").status_code == 404
    assert seller2.get(f"/api/v1/orders/{order['id']}/").status_code == 404
    w.seller_a2.refresh_from_db()
    assert not has_cap(w.seller_a2, w.a.id, Cap.VIEW)
    assert Thread.objects.filter(pk=thread["id"]).exists()  # the record stays for the others


def test_people_directory_is_scoped_to_the_business(world):
    w = world
    # A seller in A sees A's staff, can narrow to the production team, and cannot list B.
    names = {p["username"] for p in api(w.seller_a1).get(f"/api/v1/people/?business={w.a.id}").json()}
    assert {w.seller_a1.username, w.ops_a.username, w.holder_a.username, w.boss.username} <= names
    assert w.seller_b.username not in names and w.ops_b.username not in names
    production = {p["username"] for p in api(w.seller_a1).get(f"/api/v1/people/?business={w.a.id}&cap=production.manage").json()}
    assert w.ops_a.username in production and w.seller_a2.username not in production
    assert api(w.seller_a1).get(f"/api/v1/people/?business={w.b.id}").status_code == 404
    # A customer sees only the sellers of a business, whatever they ask for.
    sellers = {p["username"] for p in api(w.cust_a).get(f"/api/v1/people/?business={w.a.id}&cap=stock").json()}
    assert w.seller_a1.username in sellers and w.ops_a.username not in sellers
