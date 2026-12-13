# ========================================================================
# PROFIT & CAPITAL REPORTS START
# ========================================================================
"""Profit, cost and capital figures.

Cost allocation to partial deliveries (docs/BUSINESS-RULES.md, "Order costing"):
- An order's cost = materials issued to its production job (at weighted average
  receipt cost) + direct production costs recorded against the order.
- Cost per piece = order cost / confirmed order quantity (kept at full precision).
- Cost of units sold in a period = cost per piece x net pieces invoiced in that period
  (invoiced - credited), rounded half up to 2 decimals once per order.
- Gross profit = net invoiced sales - cost of units sold.
- Operating profit = gross profit - operating expenses of the period.
- If any order sold in the period has no cost recorded, gross and operating profit are
  reported as unavailable (null) and the orders are listed, never as zero.
- Supplier payments are cash, not cost: the cost is counted when material is issued.
- Capital contributions, withdrawals and loans are financing and never affect profit.
"""

from collections import defaultdict
from decimal import Decimal

from django.db.models import Sum

from core.money import ZERO, money, money_str

from .models import CashEntry, Expense
from .services import CAPITAL, FINANCING


def _costs_by_order(order_ids):
    from orders.models import OrderLine
    from supply.models import MaterialIssueLine

    materials = {
        r["issue__job__order_id"]: r["t"]
        for r in MaterialIssueLine.objects.filter(issue__job__order_id__in=order_ids).values("issue__job__order_id").annotate(t=Sum("amount"))
    }
    direct = {
        r["order_id"]: r["t"]
        for r in Expense.objects.filter(order_id__in=order_ids, kind=Expense.Kind.DIRECT, reversed_at__isnull=True)
        .values("order_id").annotate(t=Sum("amount"))
    }
    quantity = {r["order_id"]: r["t"] for r in OrderLine.objects.filter(order_id__in=order_ids).values("order_id").annotate(t=Sum("quantity"))}
    return materials, direct, quantity


def _net_units_by_order(business_ids=None, order_ids=None, start=None, end=None) -> dict[int, int]:
    from sales.models import CreditNoteLine, InvoiceLine

    inv = InvoiceLine.objects.all()
    cred = CreditNoteLine.objects.all()
    if business_ids is not None:
        inv = inv.filter(invoice__business_id__in=business_ids)
        cred = cred.filter(credit_note__business_id__in=business_ids)
    if order_ids is not None:
        inv = inv.filter(invoice__order_id__in=order_ids)
        cred = cred.filter(credit_note__invoice__order_id__in=order_ids)
    if start:
        inv = inv.filter(invoice__issue_date__gte=start)
        cred = cred.filter(credit_note__issued_on__gte=start)
    if end:
        inv = inv.filter(invoice__issue_date__lte=end)
        cred = cred.filter(credit_note__issued_on__lte=end)
    units: dict[int, int] = defaultdict(int)
    for r in inv.values("invoice__order_id").annotate(q=Sum("quantity")):
        units[r["invoice__order_id"]] += r["q"]
    for r in cred.values("credit_note__invoice__order_id").annotate(q=Sum("quantity")):
        units[r["credit_note__invoice__order_id"]] -= r["q"]
    return dict(units)


def order_costs(order) -> dict:
    materials, direct, quantity = _costs_by_order([order.id])
    m = materials.get(order.id) or ZERO
    d = direct.get(order.id) or ZERO
    q = quantity.get(order.id) or 0
    total = m + d
    return {"materials": m, "direct": d, "total": total, "quantity": q, "available": total > 0}


def order_profitability(order) -> dict:
    from sales.models import CreditNote, Invoice

    costs = order_costs(order)
    units = _net_units_by_order(order_ids=[order.id]).get(order.id, 0)
    invoiced = Invoice.objects.filter(order=order).aggregate(t=Sum("total"))["t"] or ZERO
    credited = CreditNote.objects.filter(invoice__order=order).aggregate(t=Sum("amount"))["t"] or ZERO
    net_sales = money(invoiced - credited)
    per_unit = costs["total"] / costs["quantity"] if costs["quantity"] else None
    if units == 0:
        cogs = ZERO
    elif costs["available"] and per_unit is not None:
        cogs = money(costs["total"] * units / costs["quantity"])
    else:
        cogs = None
    gross = money(net_sales - cogs) if cogs is not None else None
    order_value = money(sum((l.quantity * l.unit_price for l in order.lines.all()), ZERO))
    return {
        "currency": order.business.company.currency,
        "order_value": money_str(order_value),
        "cost_status": "AVAILABLE" if costs["available"] else "MISSING",
        "materials_cost": money_str(costs["materials"]),
        "direct_cost": money_str(costs["direct"]),
        "total_cost": money_str(costs["total"]),
        "ordered_pieces": costs["quantity"],
        "cost_per_piece": str(per_unit.quantize(Decimal("0.0001"))) if per_unit is not None and costs["available"] else None,
        "pieces_sold": units,
        "net_sales": money_str(net_sales),
        "cost_of_pieces_sold": money_str(cogs),
        "gross_profit": money_str(gross),
        "method": "Order cost ÷ ordered pieces × net pieces invoiced",
    }


def cost_of_sales(business_ids, start, end) -> dict[int, dict]:
    from orders.models import Order

    units = _net_units_by_order(business_ids=business_ids, start=start, end=end)
    result = {bid: {"cogs": ZERO, "missing_orders": [], "by_order": {}} for bid in business_ids}
    if not units:
        return result
    materials, direct, quantity = _costs_by_order(list(units))
    for order in Order.objects.filter(id__in=list(units)).only("id", "number", "business_id"):
        sold = units[order.id]
        if sold == 0:
            continue
        total = (materials.get(order.id) or ZERO) + (direct.get(order.id) or ZERO)
        qty = quantity.get(order.id) or 0
        if total <= 0 or qty == 0:
            result[order.business_id]["missing_orders"].append(order.number)
            continue
        cogs = money(total * sold / qty)
        result[order.business_id]["cogs"] += cogs
        result[order.business_id]["by_order"][order.id] = cogs
    return result


def _signed(qs):
    totals = defaultdict(lambda: ZERO)
    for r in qs.values("business_id", "kind", "direction").annotate(t=Sum("amount")):
        sign = 1 if r["direction"] == CashEntry.Direction.IN else -1
        totals[(r["business_id"], r["kind"])] += sign * r["t"]
    return totals


def finance_figures(business_ids, start, end) -> dict[int, dict]:
    """Sales, costs, profit, capital and cash per business for a period."""
    from sales.services import sales_figures
    from supply.models import SupplierBill, SupplierPayment

    sales = sales_figures(business_ids, start, end)
    cogs = cost_of_sales(business_ids, start, end)
    opex = {
        r["business_id"]: r["t"]
        for r in Expense.objects.filter(business_id__in=business_ids, kind=Expense.Kind.OPERATING, reversed_at__isnull=True,
                                        incurred_on__gte=start, incurred_on__lte=end).values("business_id").annotate(t=Sum("amount"))
    }
    period_cash = _signed(CashEntry.objects.filter(business_id__in=business_ids, entry_date__gte=start, entry_date__lte=end))
    to_date_cash = _signed(CashEntry.objects.filter(business_id__in=business_ids, entry_date__lte=end))
    bills = {r["business_id"]: r["t"] for r in SupplierBill.objects.filter(business_id__in=business_ids, bill_date__lte=end)
             .values("business_id").annotate(t=Sum("total"))}
    paid = {r["business_id"]: r["t"] for r in SupplierPayment.objects.filter(business_id__in=business_ids, paid_on__lte=end)
            .values("business_id").annotate(t=Sum("amount"))}
    purchases = {r["business_id"]: r["t"] for r in SupplierBill.objects.filter(business_id__in=business_ids, bill_date__gte=start, bill_date__lte=end)
                 .values("business_id").annotate(t=Sum("total"))}
    figures = {}
    for bid in business_ids:
        s = sales[bid]
        c = cogs[bid]
        operating = money(opex.get(bid) or ZERO)
        missing = c["missing_orders"]
        gross = None if missing else money(s["net_sales"] - c["cogs"])
        operating_profit = None if gross is None else money(gross - operating)

        def period_kind(kind):
            return period_cash.get((bid, kind), ZERO)

        def to_date_kind(kind):
            return to_date_cash.get((bid, kind), ZERO)

        cash_balance = sum((v for (b, _), v in to_date_cash.items() if b == bid), ZERO)
        figures[bid] = {
            **s,
            "cost_of_sales": money(c["cogs"]) if not missing else None,
            "cost_of_sales_known": money(c["cogs"]),
            "cost_missing_orders": missing,
            "gross_profit": gross,
            "operating_expenses": operating,
            "operating_profit": operating_profit,
            "purchases": money(purchases.get(bid) or ZERO),
            "supplier_payables": money((bills.get(bid) or ZERO) - (paid.get(bid) or ZERO)),
            "capital_introduced": money(period_kind(CashEntry.Kind.OWNER_CONTRIBUTION) + period_kind(CashEntry.Kind.PARTNER_CONTRIBUTION)),
            "withdrawals": money(-period_kind(CashEntry.Kind.OWNER_WITHDRAWAL)),
            "loans_net": money(period_kind(CashEntry.Kind.LOAN_RECEIVED) + period_kind(CashEntry.Kind.LOAN_REPAYMENT)),
            "capital_balance": money(sum((to_date_kind(k) for k in CAPITAL), ZERO)),
            "loan_balance": money(to_date_kind(CashEntry.Kind.LOAN_RECEIVED) + to_date_kind(CashEntry.Kind.LOAN_REPAYMENT)),
            "cash_in": money(sum((v for (b, _), v in period_cash.items() if b == bid and v > 0), ZERO)),
            "cash_balance": money(cash_balance),
            "financing_net": money(sum((v for (b, k), v in period_cash.items() if b == bid and k in FINANCING), ZERO)),
        }
    return figures

# ========================================================================
# PROFIT & CAPITAL REPORTS END
# ========================================================================
