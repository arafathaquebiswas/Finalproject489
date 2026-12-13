# ========================================================================
# DASHBOARD START
# ========================================================================
"""Dashboard figures, graphs and the records behind each figure.

Everything here is computed from the same functions as the finance and sales reports
(`finance.reports.finance_figures`, `sales.services.sales_figures`), so a dashboard
total, its drill-down list and the Excel export always agree.

Scope: the Main Boss sees every business, a holder their businesses, a seller the
sales figures of theirs. Profit is null — not zero — when cost data is missing, and
the orders without costs are listed.
"""

import datetime as dt
from collections import defaultdict
from decimal import Decimal

from django.db.models import F, Max, Sum
from django.utils import timezone

from core.access import Cap, business_ids, capability_map
from core.api import company_today, fail, iso, jsonable
from core.models import Business
from core.money import ZERO, money

SALES_KEYS = [
    "order_value", "pieces_ordered", "pieces_pending", "units_invoiced", "units_credited", "units_sold",
    "gross_invoiced", "credit_notes", "net_sales", "cash_collected", "receivables", "advances",
]
FINANCE_KEYS = [
    "cost_of_sales", "gross_profit", "operating_expenses", "operating_profit", "purchases", "supplier_payables",
    "capital_introduced", "withdrawals", "loans_net", "capital_balance", "loan_balance", "cash_in", "cash_balance",
    "financing_net",
]
NULLABLE = {"cost_of_sales", "gross_profit", "operating_profit"}
UNITS = {k: "pcs" for k in ("pieces_ordered", "pieces_pending", "units_invoiced", "units_credited", "units_sold")}
LABELS = {
    "order_value": "Confirmed order value",
    "pieces_ordered": "Pieces ordered",
    "pieces_pending": "Pieces still to deliver",
    "units_invoiced": "Pieces invoiced",
    "units_credited": "Pieces credited (returns)",
    "units_sold": "Units sold (net)",
    "gross_invoiced": "Invoiced (before credit notes)",
    "credit_notes": "Credit notes",
    "net_sales": "Net invoiced sales",
    "cash_collected": "Cash collected",
    "receivables": "Receivables (owed by buyers)",
    "advances": "Unapplied advances",
    "cost_of_sales": "Cost of units sold",
    "gross_profit": "Gross profit",
    "operating_expenses": "Operating expenses",
    "operating_profit": "Operating profit",
    "purchases": "Supplier bills",
    "supplier_payables": "Owed to suppliers",
    "capital_introduced": "Capital introduced",
    "withdrawals": "Owner withdrawals",
    "loans_net": "Loans (net)",
    "capital_balance": "Capital balance",
    "loan_balance": "Loan balance",
    "cash_in": "Cash received",
    "cash_balance": "Cash balance",
    "financing_net": "Financing (net)",
}


class Scope:
    """Which businesses a user may see on dashboards, and at what level."""

    def __init__(self, user, business_id=None):
        caps = capability_map(user)
        if business_id not in (None, ""):
            bid = int(business_id)
            if bid not in caps:
                from rest_framework.exceptions import NotFound

                raise NotFound()
            caps = {bid: caps[bid]}
        self.user = user
        self.finance_ids = sorted(b for b, c in caps.items() if Cap.DASHBOARD_FINANCE in c)
        self.sales_ids = sorted(b for b, c in caps.items() if Cap.DASHBOARD_SALES in c and b not in self.finance_ids)
        self.safety_ids = sorted(b for b, c in caps.items() if Cap.SAFETY_VIEW in c)
        if not self.finance_ids and not self.sales_ids:
            from rest_framework.exceptions import PermissionDenied

            raise PermissionDenied("Your role does not include dashboards in this business.")
        self.all_ids = self.finance_ids + self.sales_ids
        self.businesses = {b.id: b for b in Business.objects.filter(id__in=self.all_ids)}

    @property
    def company_wide(self) -> bool:
        return self.user.is_main_boss and len(self.all_ids) > 1

    def keys_for(self, bid) -> list[str]:
        return SALES_KEYS + FINANCE_KEYS if bid in self.finance_ids else SALES_KEYS

    @property
    def keys(self) -> list[str]:
        # The consolidated view shows finance figures only if every business in it allows them.
        return SALES_KEYS + FINANCE_KEYS if not self.sales_ids else SALES_KEYS


def figures(scope: Scope, start, end) -> dict[int, dict]:
    from finance.reports import finance_figures
    from sales.services import sales_figures

    out = {}
    if scope.finance_ids:
        out.update(finance_figures(scope.finance_ids, start, end))
    if scope.sales_ids:
        out.update(sales_figures(scope.sales_ids, start, end))
    return {bid: {k: out[bid].get(k) for k in scope.keys_for(bid)} | {"cost_missing_orders": out[bid].get("cost_missing_orders", [])}
            for bid in scope.all_ids}


def consolidate(per_business: dict[int, dict], keys) -> dict:
    total = {}
    for k in keys:
        values = [f.get(k) for f in per_business.values()]
        present = [v for v in values if v is not None]
        if k in NULLABLE and len(present) < len(values):
            total[k] = None  # one business without cost data makes the consolidated profit unknown
        elif k in UNITS:
            total[k] = sum(present)
        else:
            total[k] = money(sum(present, ZERO))
    total["cost_missing_orders"] = [o for f in per_business.values() for o in f.get("cost_missing_orders", [])]
    return total


def _latest_record(ids):
    from finance.models import CashEntry, Expense
    from sales.models import CreditNote, CustomerPayment, Invoice

    stamps = [
        m.objects.filter(business_id__in=ids).aggregate(t=Max("created_at"))["t"]
        for m in (Invoice, CreditNote, CustomerPayment, Expense, CashEntry)
    ]
    stamps = [s for s in stamps if s]
    return max(stamps) if stamps else None


def summary(scope: Scope, start, end) -> dict:
    per = figures(scope, start, end)
    total = consolidate(per, scope.keys)
    company = scope.user.company
    out = {
        "currency": company.currency,
        "timezone": company.timezone,
        "period": {"from": iso(start), "to": iso(end)},
        "generated_at": iso(timezone.now()),
        "latest_record_at": iso(_latest_record(scope.all_ids)),
        "company_wide": scope.company_wide,
        "level": "finance" if not scope.sales_ids else "sales",
        "labels": {k: LABELS[k] for k in scope.keys},
        "units": {k: UNITS.get(k, company.currency) for k in scope.keys},
        "totals": _with_status(total),
        "businesses": [
            {
                "id": bid,
                "name": scope.businesses[bid].name,
                "code": scope.businesses[bid].code,
                "level": "finance" if bid in scope.finance_ids else "sales",
                "figures": _with_status(per[bid]),
            }
            for bid in scope.all_ids
        ],
    }
    if scope.safety_ids:
        from safety.services import attention

        counts = attention(scope.safety_ids, company_today(company))["counts"]
        out["safety"] = counts
    return jsonable(out)


def _with_status(f: dict) -> dict:
    f = dict(f)
    if "gross_profit" in f:
        f["profit_status"] = "missing_costs" if f.get("gross_profit") is None else "ok"
    return f


# ---------------------------------------------------------------- graphs


def months(start: dt.date, end: dt.date):
    current = dt.date(start.year, start.month, 1)
    while current <= end:
        nxt = dt.date(current.year + (current.month == 12), current.month % 12 + 1, 1)
        yield max(current, start), min(nxt - dt.timedelta(days=1), end), f"{current.year}-{current.month:02d}"
        current = nxt


def monthly(scope: Scope, start, end) -> dict:
    """Monthly sales, costs and profit; units sold; capital and loans at each month end."""
    if (end - start).days > 3 * 366:
        fail("Choose a period of at most three years for monthly graphs.", "from")
    keys = scope.keys
    points = []
    for m_start, m_end, label in months(start, end):
        total = consolidate(figures(scope, m_start, m_end), keys)
        point = {"month": label, "net_sales": total["net_sales"], "units_sold": total["units_sold"], "cash_collected": total["cash_collected"]}
        if "gross_profit" in keys:
            point.update(
                {
                    "cost_of_sales": total["cost_of_sales"],
                    "gross_profit": total["gross_profit"],
                    "operating_expenses": total["operating_expenses"],
                    "operating_profit": total["operating_profit"],
                    "capital_balance": total["capital_balance"],
                    "loan_balance": total["loan_balance"],
                    "capital_introduced": total["capital_introduced"],
                    "cost_missing_orders": total["cost_missing_orders"],
                }
            )
        points.append(point)
    return jsonable(
        {"currency": scope.user.company.currency, "generated_at": iso(timezone.now()), "level": "finance" if "gross_profit" in keys else "sales", "points": points}
    )


def pieces(scope: Scope, start, end, by: str) -> dict:
    """Net pieces sold (invoiced minus credited) by style or by buyer."""
    from sales.models import CreditNoteLine, InvoiceLine

    if by not in ("style", "buyer"):
        fail("Group pieces by style or by buyer.", "by")
    inv_field = "order_line__style_code" if by == "style" else "invoice__buyer__name"
    cred_field = "order_line__style_code" if by == "style" else "credit_note__invoice__buyer__name"
    totals = defaultdict(lambda: {"pieces": 0, "value": ZERO})
    for r in (
        InvoiceLine.objects.filter(invoice__business_id__in=scope.all_ids, invoice__issue_date__gte=start, invoice__issue_date__lte=end)
        .values(inv_field)
        .annotate(q=Sum("quantity"), v=Sum("amount"))
    ):
        totals[r[inv_field]]["pieces"] += r["q"] or 0
        totals[r[inv_field]]["value"] += r["v"] or ZERO
    for r in (
        CreditNoteLine.objects.filter(credit_note__business_id__in=scope.all_ids, credit_note__issued_on__gte=start, credit_note__issued_on__lte=end)
        .values(cred_field)
        .annotate(q=Sum("quantity"), v=Sum("amount"))
    ):
        totals[r[cred_field]]["pieces"] -= r["q"] or 0
        totals[r[cred_field]]["value"] -= r["v"] or ZERO
    rows = sorted(({"label": k, "pieces": v["pieces"], "net_value": money(v["value"])} for k, v in totals.items()), key=lambda r: -r["pieces"])
    return jsonable({"by": by, "unit": "pcs", "currency": scope.user.company.currency, "rows": rows, "total_pieces": sum(r["pieces"] for r in rows)})


def outstanding(scope: Scope, as_of) -> dict:
    """What buyers owe (with overdue amounts) and, for finance users, what is owed to suppliers."""
    from sales.models import CreditNote, Invoice, PaymentAllocation

    inv = defaultdict(lambda: {"invoiced": ZERO, "credited": ZERO, "paid": ZERO, "overdue": ZERO})
    balances = {}
    for i in Invoice.objects.filter(business_id__in=scope.all_ids, issue_date__lte=as_of).select_related("buyer"):
        balances[i.id] = (i, i.total)
    for r in CreditNote.objects.filter(invoice_id__in=balances, issued_on__lte=as_of).values("invoice_id").annotate(t=Sum("amount")):
        i, b = balances[r["invoice_id"]]
        balances[r["invoice_id"]] = (i, b - r["t"])
    for r in (
        PaymentAllocation.objects.filter(invoice_id__in=balances, payment__received_on__lte=as_of).values("invoice_id").annotate(t=Sum("amount"))
    ):
        i, b = balances[r["invoice_id"]]
        balances[r["invoice_id"]] = (i, b - r["t"])
    for i, balance in balances.values():
        row = inv[(i.buyer_id, i.buyer.name)]
        row["invoiced"] += balance
        if i.due_date < as_of and balance > 0:
            row["overdue"] += balance
    receivables = sorted(
        ({"buyer": {"id": k[0], "name": k[1]}, "balance": money(v["invoiced"]), "overdue": money(v["overdue"])} for k, v in inv.items() if v["invoiced"] != 0),
        key=lambda r: -r["balance"],
    )
    out = {
        "as_of": iso(as_of),
        "currency": scope.user.company.currency,
        "receivables": receivables,
        "receivables_total": money(sum((r["balance"] for r in receivables), ZERO)),
        "overdue_total": money(sum((r["overdue"] for r in receivables), ZERO)),
    }
    if scope.finance_ids:
        from supply.models import SupplierBill, SupplierPayment

        owed = defaultdict(lambda: ZERO)
        names = {}
        for r in SupplierBill.objects.filter(business_id__in=scope.finance_ids, bill_date__lte=as_of).values("supplier_id", "supplier__name").annotate(t=Sum("total")):
            owed[r["supplier_id"]] += r["t"]
            names[r["supplier_id"]] = r["supplier__name"]
        for r in SupplierPayment.objects.filter(business_id__in=scope.finance_ids, paid_on__lte=as_of).values("supplier_id", "supplier__name").annotate(t=Sum("amount")):
            owed[r["supplier_id"]] -= r["t"]
            names[r["supplier_id"]] = r["supplier__name"]
        payables = sorted(
            ({"supplier": {"id": k, "name": names[k]}, "balance": money(v)} for k, v in owed.items() if v != 0), key=lambda r: -r["balance"]
        )
        out["payables"] = payables
        out["payables_total"] = money(sum((r["balance"] for r in payables), ZERO))
    return jsonable(out)


# ---------------------------------------------------------------- drill-down


def records(scope: Scope, figure: str, start, end, business_id=None) -> dict:
    """The records that make up one dashboard figure. `total` equals the figure."""
    from finance.models import CashEntry, Expense
    from finance.reports import cost_of_sales
    from orders.models import Order, OrderLine
    from sales.models import CreditNote, CustomerPayment, Invoice
    from sales.services import invoice_balance

    ids = scope.all_ids if business_id in (None, "") else [int(business_id)]
    if not set(ids) <= set(scope.all_ids):
        fail("This business is not in your dashboard.", "business")
    if figure not in scope.keys:
        fail("This figure is not on your dashboard.", "figure")
    rows, total = [], ZERO
    if figure in ("net_sales", "gross_invoiced", "credit_notes"):
        if figure != "credit_notes":
            for i in Invoice.objects.filter(business_id__in=ids, issue_date__gte=start, issue_date__lte=end).select_related("buyer", "order"):
                rows.append({"type": "invoice", "id": i.id, "number": i.number, "date": i.issue_date, "buyer": i.buyer.name, "order": i.order.number, "amount": i.total})
                total += i.total
        if figure != "gross_invoiced":
            sign = -1 if figure == "net_sales" else 1
            for c in CreditNote.objects.filter(business_id__in=ids, issued_on__gte=start, issued_on__lte=end).select_related("invoice__buyer"):
                rows.append({"type": "credit_note", "id": c.id, "number": c.number, "date": c.issued_on, "buyer": c.invoice.buyer.name, "amount": sign * c.amount})
                total += sign * c.amount
    elif figure == "cash_collected":
        for p in CustomerPayment.objects.filter(business_id__in=ids, received_on__gte=start, received_on__lte=end).select_related("buyer"):
            rows.append({"type": "payment", "id": p.id, "date": p.received_on, "buyer": p.buyer.name, "kind": p.kind, "amount": p.amount})
            total += p.amount
    elif figure == "receivables":
        for i in Invoice.objects.filter(business_id__in=ids, issue_date__lte=end).select_related("buyer", "order", "business__company"):
            balance = _balance_as_of(i, end)
            if balance:
                rows.append({"type": "invoice", "id": i.id, "number": i.number, "date": i.issue_date, "due": i.due_date, "buyer": i.buyer.name, "amount": balance})
                total += balance
    elif figure in ("units_sold", "units_invoiced", "units_credited"):
        from sales.models import CreditNoteLine, InvoiceLine

        if figure != "units_credited":
            for l in InvoiceLine.objects.filter(invoice__business_id__in=ids, invoice__issue_date__gte=start, invoice__issue_date__lte=end).select_related("invoice", "order_line"):
                rows.append({"type": "invoice_line", "number": l.invoice.number, "date": l.invoice.issue_date, "item": l.order_line.label(), "amount": l.quantity})
                total += l.quantity
        if figure != "units_invoiced":
            sign = -1 if figure == "units_sold" else 1
            for l in CreditNoteLine.objects.filter(credit_note__business_id__in=ids, credit_note__issued_on__gte=start, credit_note__issued_on__lte=end).select_related("credit_note", "order_line"):
                rows.append({"type": "credit_line", "number": l.credit_note.number, "date": l.credit_note.issued_on, "item": l.order_line.label(), "amount": sign * l.quantity})
                total += sign * l.quantity
    elif figure in ("cost_of_sales", "gross_profit", "operating_profit"):
        cogs = cost_of_sales(ids, start, end)
        orders = {o.id: o for o in Order.objects.filter(id__in=[oid for c in cogs.values() for oid in c["by_order"]])}
        for c in cogs.values():
            for oid, amount in c["by_order"].items():
                rows.append({"type": "order_cost", "id": oid, "number": orders[oid].number, "amount": amount})
                total += amount
            for number in c["missing_orders"]:
                rows.append({"type": "order_cost_missing", "number": number, "amount": None})
        if figure != "cost_of_sales":
            return jsonable({"figure": figure, "note": "Profit is net sales minus these costs; open net sales and operating expenses for the other parts.", "rows": rows, "total": total})
    elif figure == "operating_expenses":
        for x in Expense.objects.filter(business_id__in=ids, kind=Expense.Kind.OPERATING, reversed_at__isnull=True, incurred_on__gte=start, incurred_on__lte=end):
            rows.append({"type": "expense", "id": x.id, "date": x.incurred_on, "category": x.category, "description": x.description, "imported": x.import_batch_id is not None, "amount": x.amount})
            total += x.amount
    elif figure in ("capital_introduced", "withdrawals", "loans_net", "capital_balance", "loan_balance", "cash_balance", "cash_in", "financing_net"):
        from finance.services import CAPITAL, FINANCING

        kinds = {
            "capital_introduced": [CashEntry.Kind.OWNER_CONTRIBUTION, CashEntry.Kind.PARTNER_CONTRIBUTION],
            "withdrawals": [CashEntry.Kind.OWNER_WITHDRAWAL],
            "loans_net": [CashEntry.Kind.LOAN_RECEIVED, CashEntry.Kind.LOAN_REPAYMENT],
            "loan_balance": [CashEntry.Kind.LOAN_RECEIVED, CashEntry.Kind.LOAN_REPAYMENT],
            "capital_balance": list(CAPITAL),
            "financing_net": list(FINANCING),
        }.get(figure)
        qs = CashEntry.objects.filter(business_id__in=ids, entry_date__lte=end)
        if figure not in ("capital_balance", "loan_balance", "cash_balance"):
            qs = qs.filter(entry_date__gte=start)
        if kinds:
            qs = qs.filter(kind__in=kinds)
        if figure == "cash_in":
            qs = qs.filter(direction=CashEntry.Direction.IN)
        for e in qs.order_by("entry_date", "id"):
            signed = e.amount if e.direction == CashEntry.Direction.IN else -e.amount
            if figure == "withdrawals":
                signed = e.amount if e.direction == CashEntry.Direction.OUT else -e.amount
            rows.append({"type": "cash", "id": e.id, "date": e.entry_date, "kind": e.kind, "description": e.description, "amount": signed})
            total += signed
    elif figure in ("order_value", "pieces_ordered", "pieces_pending"):
        confirmed = Order.objects.filter(business_id__in=ids, status=Order.Status.CONFIRMED).select_related("buyer")
        if figure != "pieces_pending":
            confirmed = confirmed.filter(confirmed_at__date__gte=start, confirmed_at__date__lte=end)
        from production.services import delivery_summary

        for o in confirmed:
            if figure == "order_value":
                value = sum((l.quantity * l.unit_price for l in o.lines.all()), ZERO)
                rows.append({"type": "order", "id": o.id, "number": o.number, "buyer": o.buyer.name, "amount": money(value)})
                total += money(value)
            elif figure == "pieces_ordered":
                q = o.lines.aggregate(t=Sum("quantity"))["t"] or 0
                rows.append({"type": "order", "id": o.id, "number": o.number, "buyer": o.buyer.name, "amount": q})
                total += q
            else:
                pending = delivery_summary(o, detailed=False)["totals"]["pending"]
                if pending:
                    rows.append({"type": "order", "id": o.id, "number": o.number, "buyer": o.buyer.name, "amount": pending})
                    total += pending
    else:
        fail("Records are not available for this figure.", "figure")
    return jsonable({"figure": figure, "label": LABELS.get(figure, figure), "rows": rows[:2000], "count": len(rows), "total": total})


def _balance_as_of(invoice, as_of) -> Decimal:
    from sales.models import PaymentAllocation

    credited = invoice.credit_notes.filter(issued_on__lte=as_of).aggregate(t=Sum("amount"))["t"] or ZERO
    paid = PaymentAllocation.objects.filter(invoice=invoice, payment__received_on__lte=as_of).aggregate(t=Sum("amount"))["t"] or ZERO
    return money(invoice.total - credited - paid)

# ========================================================================
# DASHBOARD END
# ========================================================================
