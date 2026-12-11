"""Acceptance: two sellers decide on the same revision at the same moment.

Runs real parallel transactions against PostgreSQL. Exactly one decision takes effect;
the other seller gets 409 naming who decided first; the buyer gets one event.
"""

import threading
import uuid

import pytest
from django.db import connection

from notify.models import Notification, NotificationEvent
from orders.models import Order, OrderRevision

from .helpers import api, build_world, place_order


@pytest.mark.concurrency
@pytest.mark.django_db(transaction=True)
def test_simultaneous_decisions_give_one_result():
    if connection.vendor != "postgresql":
        pytest.skip("Row locking needs PostgreSQL")
    w = build_world()
    order = place_order(w.cust_both, w.a, w.polo, 100, "450")
    clients = [api(w.seller_a1), api(w.seller_a2)]
    barrier = threading.Barrier(2)
    results = [None, None]

    def decide(i, decision):
        barrier.wait()
        body = {"decision": decision, "revision": 1, "key": str(uuid.uuid4())}
        if decision == "reject":
            body["reason"] = "Capacity is full"
        try:
            results[i] = clients[i].post(f"/api/v1/orders/{order['id']}/decide/", body, format="json")
        finally:
            connection.close()

    threads = [threading.Thread(target=decide, args=(0, "confirm")), threading.Thread(target=decide, args=(1, "reject"))]
    for t in threads:
        t.start()
    for t in threads:
        t.join()

    codes = sorted(r.status_code for r in results)
    assert codes == [200, 409], [r.content for r in results]
    loser = next(r for r in results if r.status_code == 409)
    assert "already" in loser.json()["detail"]
    o = Order.objects.get(pk=order["id"])
    assert o.status in (Order.Status.CONFIRMED, Order.Status.REJECTED)
    assert OrderRevision.objects.filter(order=o, status__in=["CONFIRMED", "REJECTED"]).count() == 1
    events = NotificationEvent.objects.filter(key__startswith=f"order:{o.id}:rev:1:decision")
    assert events.count() == 1
    assert Notification.objects.filter(event__in=events, recipient=w.cust_both).count() == 1


@pytest.mark.django_db
def test_repeated_tap_is_one_decision(world):
    w = world
    order = place_order(w.cust_both, w.a, w.polo, 10, "450")
    seller = api(w.seller_a1)
    key = str(uuid.uuid4())
    for _ in range(3):
        r = seller.post(f"/api/v1/orders/{order['id']}/decide/", {"decision": "confirm", "revision": 1, "key": key}, format="json")
        assert r.status_code == 200
    assert Order.objects.get(pk=order["id"]).lines.count() == 1
    assert NotificationEvent.objects.filter(key=f"order:{order['id']}:rev:1:decision").count() == 1


@pytest.mark.django_db
def test_seller_revision_needs_buyer_agreement(world):
    w = world
    order = place_order(w.cust_both, w.a, w.polo, 10, "450")
    seller = api(w.seller_a1)
    r = seller.post(
        f"/api/v1/orders/{order['id']}/propose/",
        {"revision": 1, "key": str(uuid.uuid4()), "delivery_date": "2027-03-01", "note": "Need more time",
         "lines": [{"garment": w.polo.id, "colour": "Navy", "size": "M", "quantity": 10, "unit_price": "470"}]},
        format="json",
    )
    assert r.status_code == 200, r.content
    assert r.json()["current_revision"] == 2
    # The seller cannot confirm their own revision before the buyer agrees.
    r = seller.post(f"/api/v1/orders/{order['id']}/decide/", {"decision": "confirm", "revision": 2, "key": "k2"}, format="json")
    assert r.status_code == 409
    r = api(w.cust_both).post(f"/api/v1/orders/{order['id']}/respond/", {"response": "accept", "revision": 2, "key": "b1"}, format="json")
    assert r.status_code == 200, r.content
    r = seller.post(f"/api/v1/orders/{order['id']}/decide/", {"decision": "confirm", "revision": r.json()["current_revision"], "key": "k3"}, format="json")
    assert r.status_code == 200, r.content
    assert r.json()["status"] == "CONFIRMED"
    assert r.json()["total_value"] == "4700.00"
