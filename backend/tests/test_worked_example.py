"""Acceptance: the worked example from the brief.

1,000 polos at BDT 450. Deliver and invoice 600, collect 170,000, and 210,000 of cost
belongs to the 600 sold (the order's total cost is 350,000: 300,000 of fabric issued to
the job plus 50,000 of direct cost; 350,000 x 600 / 1,000 = 210,000).
Expected: order value 450,000; invoiced 270,000; receivable 100,000; gross profit
60,000; 400 pending. With 20,000 operating expenses, operating profit 40,000. A
separate 500,000 owner contribution changes capital and cash but neither profit.
"""

import io
from decimal import Decimal

from openpyxl import load_workbook

from .helpers import api, confirm, dispatch, place_order, produce_and_pack


def _figures(client, business):
    r = client.get(f"/api/v1/finance/summary/?business={business.id}")
    assert r.status_code == 200, r.content
    return r.json()["businesses"][0]


def test_worked_example(world):
    w = world
    holder = api(w.holder_a)
    order = place_order(w.cust_both, w.a, w.polo, 1000, "450")
    order = confirm(w.seller_a1, order["id"])
    assert order["status"] == "CONFIRMED"
    order_line = order["lines"][0]["id"]

    # Purchase fabric on credit, receive it, pay the supplier, issue it to the job.
    bill = holder.post("/api/v1/supplier-bills/", {
        "business": w.a.id, "supplier": w.supplier_a.id, "number": "DF-1001",
        "lines": [{"item": w.fabric_a.id, "unit": "M", "quantity": "2000", "unit_price": "150"}],
    }, format="json")
    assert bill.status_code == 201, bill.content
    r = holder.post("/api/v1/goods-receipts/", {
        "business": w.a.id, "location": w.store_a.id, "bill": bill.json()["id"],
        "lines": [{"item": w.fabric_a.id, "unit": "M", "quantity": "2000"}],
    }, format="json")
    assert r.status_code == 201, r.content
    r = holder.post("/api/v1/supplier-payments/", {
        "business": w.a.id, "supplier": w.supplier_a.id, "bill": bill.json()["id"], "amount": "300000",
    }, format="json")
    assert r.status_code == 201, r.content
    from production.models import Job

    job = Job.objects.get(order_id=order["id"])
    r = api(w.ops_a).post("/api/v1/material-issues/", {
        "business": w.a.id, "job": job.id, "location": w.store_a.id,
        "lines": [{"item": w.fabric_a.id, "unit": "M", "quantity": "2000"}],
    }, format="json")
    assert r.status_code == 201, r.content
    # Metres are not pieces: the wrong unit is refused.
    bad = api(w.ops_a).post("/api/v1/material-issues/", {
        "business": w.a.id, "job": job.id, "location": w.store_a.id,
        "lines": [{"item": w.fabric_a.id, "unit": "PCS", "quantity": "1"}],
    }, format="json")
    assert bad.status_code == 400

    r = holder.post("/api/v1/expenses/", {"business": w.a.id, "kind": "DIRECT", "order": order["id"], "amount": "50000", "category": "Embroidery"}, format="json")
    assert r.status_code == 201, r.content

    # Make, pack, deliver and invoice 600.
    produce_and_pack(w.ops_a, order["id"], 600)
    r = dispatch(w.ops_a, order["id"], order_line, 600)
    assert r.status_code == 201, r.content
    inv = api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/invoices/", {"all_delivered": True}, format="json")
    assert inv.status_code == 201, inv.content
    assert inv.json()["total"] == "270000.00"
    r = api(w.seller_a1).post("/api/v1/payments/", {"business": w.a.id, "buyer": w.buyer_both.id, "amount": "170000", "invoice": inv.json()["id"]}, format="json")
    assert r.status_code == 201, r.content
    r = holder.post("/api/v1/expenses/", {"business": w.a.id, "kind": "OPERATING", "amount": "20000", "category": "Rent"}, format="json")
    assert r.status_code == 201, r.content

    before = _figures(holder, w.a)
    r = holder.post("/api/v1/cashbook/", {"business": w.a.id, "kind": "OWNER_CONTRIBUTION", "amount": "500000", "description": "Owner capital"}, format="json")
    assert r.status_code == 201, r.content
    f = _figures(holder, w.a)

    assert f["order_value"] == "450000.00"
    assert f["net_sales"] == "270000.00"
    assert f["units_sold"] == 600
    assert f["cash_collected"] == "170000.00"
    assert f["receivables"] == "100000.00"
    assert f["cost_of_sales"] == "210000.00"
    assert f["gross_profit"] == "60000.00"
    assert f["pieces_pending"] == 400
    assert f["operating_expenses"] == "20000.00"
    assert f["operating_profit"] == "40000.00"
    # The supplier payment is cash, not a second cost.
    assert f["supplier_payables"] == "0.00"
    # The contribution changes capital and cash, never profit.
    assert f["capital_introduced"] == "500000.00"
    assert before["capital_balance"] == "0.00" and f["capital_balance"] == "500000.00"
    assert Decimal(f["cash_balance"]) - Decimal(before["cash_balance"]) == Decimal("500000.00")
    assert (before["gross_profit"], before["operating_profit"]) == (f["gross_profit"], f["operating_profit"])
    # Cash: +170,000 collected - 300,000 supplier - 50,000 direct - 20,000 rent + 500,000 capital.
    assert f["cash_balance"] == "300000.00"

    # The order's own view agrees.
    p = holder.get(f"/api/v1/orders/{order['id']}/profitability/").json()
    assert p["total_cost"] == "350000.00"
    assert p["materials_cost"] == "300000.00" and p["direct_cost"] == "50000.00"
    assert p["cost_per_piece"] == "350.0000"
    assert p["pieces_sold"] == 600
    assert p["cost_of_pieces_sold"] == "210000.00"
    assert p["gross_profit"] == "60000.00"

    # The dashboard shows the same figures, and the records behind them add up.
    d = holder.get(f"/api/v1/dashboard/summary/?business={w.a.id}").json()
    assert d["totals"]["gross_profit"] == "60000.00"
    assert d["totals"]["operating_profit"] == "40000.00"
    assert d["totals"]["profit_status"] == "ok"
    for figure, expected in (("net_sales", "270000.00"), ("receivables", "100000.00"), ("cost_of_sales", "210000.00"),
                             ("operating_expenses", "20000.00"), ("cash_collected", "170000.00"), ("pieces_pending", 400)):
        rec = holder.get(f"/api/v1/dashboard/records/?business={w.a.id}&figure={figure}").json()
        assert str(rec["total"]) == str(expected), (figure, rec)

    # The export matches the dashboard.
    x = holder.get(f"/api/v1/exports/dashboard.xlsx?business={w.a.id}")
    assert x.status_code == 200
    wb = load_workbook(io.BytesIO(x.content))
    summary = {row[0].value: row[2].value for row in wb["Summary"].iter_rows(min_row=6) if row[0].value}
    assert Decimal(str(summary["Gross profit"])) == Decimal("60000")
    assert Decimal(str(summary["Operating profit"])) == Decimal("40000")
    assert Decimal(str(summary["Receivables (owed by buyers)"])) == Decimal("100000")
    assert summary["Pieces still to deliver"] == 400
    assert isinstance(summary["Net invoiced sales"], (int, float))  # a real number cell, not text


def test_missing_cost_is_not_zero_profit(world):
    w = world
    order = confirm(w.seller_a1, place_order(w.cust_both, w.a, w.polo, 10, "450")["id"])
    produce_and_pack(w.ops_a, order["id"], 10)
    assert dispatch(w.ops_a, order["id"], order["lines"][0]["id"], 10).status_code == 201
    assert api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/invoices/", {"all_delivered": True}, format="json").status_code == 201
    d = api(w.holder_a).get(f"/api/v1/dashboard/summary/?business={w.a.id}").json()
    assert d["totals"]["gross_profit"] is None
    assert d["totals"]["operating_profit"] is None
    assert d["totals"]["profit_status"] == "missing_costs"
    assert d["totals"]["cost_missing_orders"] == [order["number"]]
    assert d["totals"]["net_sales"] == "4500.00"
