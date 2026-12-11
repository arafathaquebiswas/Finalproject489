"""Production and partial fulfilment: stage limits, partial shipments, idempotent
dispatch, returns, and ordered / delivered / invoiced reconciliation."""

from production.models import Job
from supply.models import StockMovement

from .helpers import api, confirm, dispatch, place_order


def _setup(w, qty=100):
    order = confirm(w.seller_a1, place_order(w.cust_both, w.a, w.polo, qty, "450")["id"])
    return order, order["lines"][0]["id"], Job.objects.get(order_id=order["id"])


def test_stages_cannot_run_ahead(world):
    w = world
    order, line, job = _setup(w)
    ops = api(w.ops_a)
    jl = job.lines.first().id
    assert ops.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": "SEWING", "quantity": 1, "job_line": jl}, format="json").status_code == 400
    assert ops.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": "CUTTING", "quantity": 101, "job_line": jl}, format="json").status_code == 400
    assert ops.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": "CUTTING", "quantity": 100, "job_line": jl}, format="json").status_code == 201
    # Sellers see production but cannot record it.
    assert api(w.seller_a1).post(f"/api/v1/jobs/{job.id}/stages/", {"stage": "SEWING", "quantity": 1, "job_line": jl}, format="json").status_code == 403


def test_partial_shipments_returns_and_reconciliation(world):
    w = world
    order, line, job = _setup(w)
    ops = api(w.ops_a)
    jl = job.lines.first().id
    for stage in ("CUTTING", "SEWING", "FINISHING"):
        ops.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": stage, "quantity": 100, "job_line": jl}, format="json")
    ops.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": "PACKING", "quantity": 60, "job_line": jl}, format="json")

    first = dispatch(w.ops_a, order["id"], line, 40, client_ref="truck-1")
    assert first.status_code == 201, first.content
    assert first.json()["delivery"]["totals"]["pending"] == 60
    # The same dispatch sent again (lost response, retry) changes nothing.
    again = dispatch(w.ops_a, order["id"], line, 40, client_ref="truck-1")
    assert again.status_code == 200 and again.json()["id"] == first.json()["id"]
    assert StockMovement.objects.filter(kind="DISPATCH").count() == 1
    # Only packed pieces can leave.
    assert dispatch(w.ops_a, order["id"], line, 21).status_code == 400
    assert dispatch(w.ops_a, order["id"], line, 20, client_ref="truck-2").json()["delivery"]["totals"]["pending"] == 40

    inv = api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/invoices/", {"all_delivered": True}, format="json").json()
    assert inv["total"] == "27000.00"
    assert api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/invoices/", {"all_delivered": True}, format="json").status_code == 400

    r = api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/returns/", {"reason": "Stitching fault", "lines": [{"order_line": line, "quantity": 5}], "client_ref": "ret-1"}, format="json")
    assert r.status_code == 201, r.content
    assert r.json()["delivery"]["totals"]["pending"] == 45
    cn = api(w.seller_a1).post(f"/api/v1/invoices/{inv['id']}/credit-notes/", {"reason": "Returned 5", "lines": [{"order_line": line, "quantity": 5}]}, format="json")
    assert cn.status_code == 201, cn.content

    detail = api(w.seller_a1).get(f"/api/v1/orders/{order['id']}/").json()
    s = detail["sales"]
    assert (s["ordered_quantity"], s["delivered_quantity"], s["invoiced_quantity"], s["credited_quantity"]) == (100, 55, 60, 5)
    assert s["invoiced_quantity"] - s["credited_quantity"] == s["delivered_quantity"]
    assert s["invoiceable_quantity"] == 0

    # The buyer sees a delivery summary without the factory's stage counts.
    buyer_view = api(w.cust_both).get(f"/api/v1/orders/{order['id']}/delivery/").json()
    staff_view = api(w.ops_a).get(f"/api/v1/orders/{order['id']}/delivery/").json()
    assert buyer_view["totals"]["pending"] == 45
    assert "stages" not in buyer_view["lines"][0] and "stages" in staff_view["lines"][0]
