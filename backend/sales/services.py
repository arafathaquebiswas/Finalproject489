# ========================================================================
# INVOICES & PAYMENTS: BUSINESS RULES START
# ========================================================================
"""Invoices, payments, advances, credit notes and buyer statements.

Quantities are kept separately and reconcile: ordered >= delivered (dispatched - returned)
>= invoiced - credited. An invoice can only bill delivered pieces not yet billed.

Figures (see docs/BUSINESS-RULES.md):
- units sold      = pieces invoiced - pieces credited
- net sales       = invoice totals - credit notes
- cash collected  = customer payments received
- receivables     = invoice totals - credit notes - payments applied
- advances        = payments received but not yet applied to an invoice
"""

from collections import defaultdict
from datetime import timedelta
from decimal import Decimal

from django.db import IntegrityError, transaction
from django.db.models import F, Sum

from core.access import Cap, staff_user_ids
from core.api import as_date, as_int, company_today, fail, get_or_404, iso, user_brief
from core.audit import audit
from core.models import next_number
from core.money import ZERO, money, money_str
from core.realtime import send_to_users

from .models import CreditNote, CreditNoteLine, CustomerPayment, Invoice, InvoiceLine, PaymentAllocation


def _sum(qs, field="amount") -> Decimal:
    return qs.aggregate(t=Sum(field))["t"] or ZERO


def invoice_credits(invoice) -> Decimal:
    return _sum(invoice.credit_notes.all())


def invoice_paid(invoice) -> Decimal:
    return _sum(invoice.allocations.all())


def invoice_balance(invoice) -> Decimal:
    return money(invoice.total - invoice_credits(invoice) - invoice_paid(invoice))


def payment_unapplied(payment) -> Decimal:
    return money(payment.amount - _sum(payment.allocations.all()))


def _per_line(model, field, ids):
    return {r["order_line_id"]: r["q"] for r in model.objects.filter(order_line_id__in=ids).values("order_line_id").annotate(q=Sum(field))}


def billing_state(order):
    """Per order line: delivered, invoiced, credited and still invoiceable pieces."""
    from production.services import shipped_and_returned

    lines = list(order.lines.all())
    ids = [l.id for l in lines]
    shipped, returned = shipped_and_returned(ids)
    invoiced = _per_line(InvoiceLine, "quantity", ids)
    credited = _per_line(CreditNoteLine, "quantity", ids)
    state = {}
    for l in lines:
        delivered = shipped.get(l.id, 0) - returned.get(l.id, 0)
        net_invoiced = invoiced.get(l.id, 0) - credited.get(l.id, 0)
        state[l.id] = {
            "line": l,
            "delivered": delivered,
            "invoiced": invoiced.get(l.id, 0),
            "credited": credited.get(l.id, 0),
            "invoiceable": max(delivered - net_invoiced, 0),
        }
    return state


def _live(order):
    from orders.services import buyer_user_ids

    send_to_users(buyer_user_ids(order) + staff_user_ids(order.business_id, Cap.SALES_VIEW), "order.updated", {"id": order.id})


def issue_invoice(user, order, data) -> tuple[Invoice, bool]:
    from orders.models import Order

    client_ref = str(data.get("client_ref", ""))[:64]
    try:
        with transaction.atomic():
            order = Order.objects.select_for_update(of=("self",)).select_related("business__company", "buyer").get(pk=order.pk)
            if client_ref:
                existing = Invoice.objects.filter(order=order, client_ref=client_ref).first()
                if existing:
                    return existing, False
            if order.status != Order.Status.CONFIRMED:
                fail("Only a confirmed order can be invoiced.")
            state = billing_state(order)
            requested = []
            if data.get("all_delivered"):
                requested = [(s["line"], s["invoiceable"]) for s in state.values() if s["invoiceable"] > 0]
            else:
                raw = data.get("lines")
                if not isinstance(raw, list) or not raw:
                    fail("Choose the delivered pieces to invoice.", "lines")
                for i, item in enumerate(raw, 1):
                    s = state.get(as_int(item.get("order_line"), "lines"))
                    if s is None:
                        fail(f"Line {i} is not part of this order.", "lines")
                    try:
                        q = int(str(item.get("quantity")))
                    except (TypeError, ValueError):
                        fail(f"Line {i}: enter a whole number of pieces.", "lines")
                    if q < 0:
                        fail(f"Line {i}: the quantity cannot be negative.", "lines")
                    if q > s["invoiceable"]:
                        fail(f"{s['line'].label()}: only {s['invoiceable']} delivered pieces are not yet invoiced.", "lines")
                    if q:
                        requested.append((s["line"], q))
            if not requested:
                fail("There are no delivered pieces left to invoice.", "lines")
            issue_date = as_date(data.get("issue_date"), "issue_date") or company_today(order.business.company)
            due_date = as_date(data.get("due_date"), "due_date") or issue_date + timedelta(days=30)
            if due_date < issue_date:
                fail("The due date is before the invoice date.", "due_date")
            invoice = Invoice.objects.create(
                business=order.business, order=order, buyer=order.buyer, number=next_number(order.business, "invoice", "INV"),
                issue_date=issue_date, due_date=due_date, total=ZERO, note=str(data.get("note", "")), created_by=user, client_ref=client_ref,
            )
            total = ZERO
            for line, q in requested:
                amount = money(line.unit_price * q)
                InvoiceLine.objects.create(invoice=invoice, order_line=line, quantity=q, unit_price=line.unit_price, amount=amount)
                total += amount
            invoice.total = money(total)
            invoice.save(update_fields=["total"])
            apply_advances(order.business, order.buyer)
            audit(user, "sales.invoice_issued", invoice, business=order.business, order=order.number, number=invoice.number,
                  total=invoice.total, pieces=sum(q for _, q in requested))
            _live(order)
    except IntegrityError:
        if client_ref:
            return Invoice.objects.get(order=order, client_ref=client_ref), False
        raise
    return invoice, True


def apply_advances(business, buyer) -> Decimal:
    """Apply unapplied payments to open invoices, oldest first. A payment linked to an
    order is applied only to that order's invoices. Returns the amount applied."""
    payments = list(CustomerPayment.objects.select_for_update().filter(business=business, buyer=buyer).order_by("received_on", "id"))
    invoices = list(Invoice.objects.select_for_update().filter(business=business, buyer=buyer).order_by("issue_date", "id"))
    available = {p.id: payment_unapplied(p) for p in payments}
    applied = ZERO
    for inv in invoices:
        balance = invoice_balance(inv)
        if balance <= 0:
            continue
        candidates = [p for p in payments if p.order_id == inv.order_id] + [p for p in payments if p.order_id is None]
        for p in candidates:
            if balance <= 0:
                break
            amount = min(available[p.id], balance)
            if amount <= 0:
                continue
            allocation, created = PaymentAllocation.objects.get_or_create(payment=p, invoice=inv, defaults={"amount": amount})
            if not created:
                allocation.amount = money(allocation.amount + amount)
                allocation.save(update_fields=["amount"])
            available[p.id] -= amount
            balance -= amount
            applied += amount
    return applied


def record_payment(user, business, data) -> tuple[CustomerPayment, bool]:
    from crm.models import Buyer, BuyerAccount
    from finance.services import post_cash
    from orders.models import Order

    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = CustomerPayment.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    buyer_id = as_int(data.get("buyer"), "buyer")
    if not BuyerAccount.objects.filter(business=business, buyer_id=buyer_id).exists():
        fail("This buyer has no account with this business.", "buyer")
    buyer = Buyer.objects.get(pk=buyer_id)
    kind = data.get("kind") or CustomerPayment.Kind.PAYMENT
    if kind not in CustomerPayment.Kind.values:
        fail("Choose deposit or payment.", "kind")
    try:
        amount = money(data.get("amount"))
    except ValueError:
        fail("Enter the amount received.", "amount")
    if amount <= 0:
        fail("The amount must be more than zero.", "amount")
    order = None
    if data.get("order"):
        order = get_or_404(Order.objects.filter(business=business, buyer=buyer), pk=as_int(data["order"], "order"))
    invoice = None
    if data.get("invoice"):
        invoice = get_or_404(Invoice.objects.filter(business=business, buyer=buyer), pk=as_int(data["invoice"], "invoice"))
        order = order or invoice.order
    try:
        with transaction.atomic():
            payment = CustomerPayment.objects.create(
                business=business, buyer=buyer, order=order, kind=kind, amount=amount,
                received_on=as_date(data.get("received_on"), "received_on") or company_today(business.company),
                method=str(data.get("method", ""))[:40], reference=str(data.get("reference", ""))[:100],
                recorded_by=user, client_ref=client_ref,
            )
            post_cash(business, "CUSTOMER_RECEIPT", amount, payment.received_on, f"{payment.get_kind_display()} from {buyer.name}",
                      user, source_type="customer_payment", source_id=payment.id, counterparty=buyer.name)
            if invoice is not None:
                locked = Invoice.objects.select_for_update().get(pk=invoice.pk)
                portion = min(amount, invoice_balance(locked))
                if portion > 0:
                    PaymentAllocation.objects.create(payment=payment, invoice=locked, amount=portion)
            apply_advances(business, buyer)
            audit(user, "sales.payment_recorded", payment, business=business, buyer=buyer.name, amount=amount, kind=kind,
                  invoice=invoice.number if invoice else None)
            if order:
                _live(order)
    except IntegrityError:
        if client_ref:
            return CustomerPayment.objects.get(business=business, client_ref=client_ref), False
        raise
    return payment, True


def issue_credit_note(user, invoice, data) -> tuple[CreditNote, bool]:
    reason = str(data.get("reason", "")).strip()
    if not reason:
        fail("Give the reason for the credit note.", "reason")
    client_ref = str(data.get("client_ref", ""))[:64]
    try:
        with transaction.atomic():
            invoice = Invoice.objects.select_for_update(of=("self",)).select_related("business__company", "order").get(pk=invoice.pk)
            if client_ref:
                existing = CreditNote.objects.filter(invoice=invoice, client_ref=client_ref).first()
                if existing:
                    return existing, False
            lines = []
            raw = data.get("lines") or []
            if raw:
                on_invoice = {l.order_line_id: l for l in invoice.lines.all()}
                credited = {
                    r["order_line_id"]: r["q"]
                    for r in CreditNoteLine.objects.filter(credit_note__invoice=invoice).values("order_line_id").annotate(q=Sum("quantity"))
                }
                for i, item in enumerate(raw, 1):
                    inv_line = on_invoice.get(as_int(item.get("order_line"), "lines"))
                    if inv_line is None:
                        fail(f"Line {i} was not billed on this invoice.", "lines")
                    q = int(str(item.get("quantity", 0)))
                    left = inv_line.quantity - credited.get(inv_line.order_line_id, 0)
                    if q < 1 or q > left:
                        fail(f"Line {i}: between 1 and {left} pieces can be credited.", "lines")
                    lines.append((inv_line, q, money(inv_line.unit_price * q)))
                amount = money(sum((a for _, _, a in lines), ZERO))
            else:
                try:
                    amount = money(data.get("amount"))
                except ValueError:
                    fail("Enter the amount to credit or choose returned pieces.", "amount")
            if amount <= 0:
                fail("The credit must be more than zero.", "amount")
            if amount > invoice.total - invoice_credits(invoice):
                fail("A credit note cannot exceed what is left of the invoice.", "amount")
            sales_return = None
            if data.get("sales_return"):
                from production.models import SalesReturn

                sales_return = get_or_404(SalesReturn.objects.filter(order=invoice.order), pk=as_int(data["sales_return"], "sales_return"))
            note = CreditNote.objects.create(
                business=invoice.business, invoice=invoice, number=next_number(invoice.business, "credit", "CRN"),
                issued_on=as_date(data.get("issued_on"), "issued_on") or company_today(invoice.business.company),
                amount=amount, reason=reason, sales_return=sales_return, created_by=user, client_ref=client_ref,
            )
            for inv_line, q, a in lines:
                CreditNoteLine.objects.create(credit_note=note, order_line=inv_line.order_line, quantity=q, unit_price=inv_line.unit_price, amount=a)
            # If payments now exceed what is owed, release the excess back to the buyer's advance.
            excess = invoice_paid(invoice) - (invoice.total - invoice_credits(invoice))
            for allocation in invoice.allocations.select_for_update().order_by("-id"):
                if excess <= 0:
                    break
                cut = min(excess, allocation.amount)
                allocation.amount = money(allocation.amount - cut)
                excess -= cut
                if allocation.amount == 0:
                    allocation.delete()
                else:
                    allocation.save(update_fields=["amount"])
            audit(user, "sales.credit_note_issued", note, business=invoice.business, invoice=invoice.number, amount=amount, reason=reason)
            _live(invoice.order)
    except IntegrityError:
        if client_ref:
            return CreditNote.objects.get(invoice=invoice, client_ref=client_ref), False
        raise
    return note, True


# ---------------------------------------------------------------- reporting


def invoice_payload(inv: Invoice, detail: bool = False, today=None) -> dict:
    credits = invoice_credits(inv)
    paid = invoice_paid(inv)
    balance = money(inv.total - credits - paid)
    today = today or company_today(inv.business.company)
    status = "PAID" if balance <= 0 else ("OVERDUE" if inv.due_date < today else ("PART_PAID" if paid > 0 else "OPEN"))
    data = {
        "id": inv.id,
        "business": inv.business_id,
        "number": inv.number,
        "order": {"id": inv.order_id, "number": inv.order.number},
        "buyer": {"id": inv.buyer_id, "name": inv.buyer.name},
        "issue_date": iso(inv.issue_date),
        "due_date": iso(inv.due_date),
        "total": money_str(inv.total),
        "credited": money_str(credits),
        "paid": money_str(paid),
        "balance": money_str(balance),
        "status": status,
        "currency": inv.business.company.currency,
    }
    if detail:
        data["lines"] = [
            {"order_line": l.order_line_id, "label": l.order_line.label(), "quantity": l.quantity,
             "unit_price": money_str(l.unit_price), "amount": money_str(l.amount)}
            for l in inv.lines.select_related("order_line")
        ]
        data["credit_notes"] = [
            {"id": c.id, "number": c.number, "issued_on": iso(c.issued_on), "amount": money_str(c.amount), "reason": c.reason}
            for c in inv.credit_notes.all()
        ]
        data["payments"] = [
            {"payment": a.payment_id, "received_on": iso(a.payment.received_on), "kind": a.payment.kind, "amount": money_str(a.amount)}
            for a in inv.allocations.select_related("payment")
        ]
        data["note"] = inv.note
    return data


def payment_payload(p: CustomerPayment) -> dict:
    return {
        "id": p.id,
        "business": p.business_id,
        "buyer": {"id": p.buyer_id, "name": p.buyer.name},
        "order": {"id": p.order_id, "number": p.order.number} if p.order_id else None,
        "kind": p.kind,
        "amount": money_str(p.amount),
        "unapplied": money_str(payment_unapplied(p)),
        "received_on": iso(p.received_on),
        "method": p.method,
        "reference": p.reference,
        "recorded_by": user_brief(p.recorded_by),
    }


def statement(business, buyer) -> dict:
    entries = []
    for inv in Invoice.objects.filter(business=business, buyer=buyer).select_related("order"):
        entries.append({"date": inv.issue_date, "order": 0, "kind": "INVOICE", "reference": inv.number,
                        "detail": f"Order {inv.order.number}", "debit": inv.total, "credit": ZERO, "due_date": inv.due_date})
    for c in CreditNote.objects.filter(business=business, invoice__buyer=buyer).select_related("invoice"):
        entries.append({"date": c.issued_on, "order": 1, "kind": "CREDIT_NOTE", "reference": c.number,
                        "detail": f"{c.reason} (invoice {c.invoice.number})", "debit": ZERO, "credit": c.amount, "due_date": None})
    for p in CustomerPayment.objects.filter(business=business, buyer=buyer):
        entries.append({"date": p.received_on, "order": 2, "kind": p.kind, "reference": p.reference or f"Receipt {p.id}",
                        "detail": p.method, "debit": ZERO, "credit": p.amount, "due_date": None})
    entries.sort(key=lambda e: (e["date"], e["order"]))
    running = ZERO
    rows = []
    for e in entries:
        running += e["debit"] - e["credit"]
        rows.append({"date": iso(e["date"]), "kind": e["kind"], "reference": e["reference"], "detail": e["detail"],
                     "debit": money_str(e["debit"]), "credit": money_str(e["credit"]), "balance": money_str(running),
                     "due_date": iso(e["due_date"])})
    invoices = list(Invoice.objects.filter(business=business, buyer=buyer))
    open_balance = money(sum((max(invoice_balance(i), ZERO) for i in invoices), ZERO))
    advance = money(sum((payment_unapplied(p) for p in CustomerPayment.objects.filter(business=business, buyer=buyer)), ZERO))
    return {
        "business": {"id": business.id, "name": business.name},
        "buyer": {"id": buyer.id, "name": buyer.name},
        "currency": business.company.currency,
        "entries": rows,
        "outstanding": money_str(open_balance),
        "advance": money_str(advance),
        "balance": money_str(running),
    }


def sales_figures(business_ids, start, end) -> dict[int, dict]:
    from orders.models import Order, OrderLine
    from production.models import SalesReturnLine, ShipmentLine

    result = {bid: defaultdict(lambda: ZERO) for bid in business_ids}

    def add(rows, key, name):
        for r in rows:
            result[r[key]][name] += r["t"] or ZERO

    in_period_inv = {"invoice__issue_date__gte": start, "invoice__issue_date__lte": end, "invoice__business_id__in": business_ids}
    add(InvoiceLine.objects.filter(**in_period_inv).values("invoice__business_id").annotate(t=Sum("quantity")), "invoice__business_id", "units_invoiced")
    add(CreditNoteLine.objects.filter(credit_note__issued_on__gte=start, credit_note__issued_on__lte=end, credit_note__business_id__in=business_ids)
        .values("credit_note__business_id").annotate(t=Sum("quantity")), "credit_note__business_id", "units_credited")
    add(Invoice.objects.filter(business_id__in=business_ids, issue_date__gte=start, issue_date__lte=end).values("business_id").annotate(t=Sum("total")),
        "business_id", "gross_invoiced")
    add(CreditNote.objects.filter(business_id__in=business_ids, issued_on__gte=start, issued_on__lte=end).values("business_id").annotate(t=Sum("amount")),
        "business_id", "credit_notes")
    add(CustomerPayment.objects.filter(business_id__in=business_ids, received_on__gte=start, received_on__lte=end).values("business_id").annotate(t=Sum("amount")),
        "business_id", "cash_collected")
    # Balances as at the end date.
    add(Invoice.objects.filter(business_id__in=business_ids, issue_date__lte=end).values("business_id").annotate(t=Sum("total")), "business_id", "_inv_to_date")
    add(CreditNote.objects.filter(business_id__in=business_ids, issued_on__lte=end).values("business_id").annotate(t=Sum("amount")), "business_id", "_cred_to_date")
    add(PaymentAllocation.objects.filter(invoice__business_id__in=business_ids, payment__received_on__lte=end, invoice__issue_date__lte=end)
        .values("invoice__business_id").annotate(t=Sum("amount")), "invoice__business_id", "_alloc_to_date")
    add(CustomerPayment.objects.filter(business_id__in=business_ids, received_on__lte=end).values("business_id").annotate(t=Sum("amount")),
        "business_id", "_paid_to_date")
    add(PaymentAllocation.objects.filter(payment__business_id__in=business_ids, payment__received_on__lte=end)
        .values("payment__business_id").annotate(t=Sum("amount")), "payment__business_id", "_alloc_of_paid")
    confirmed = Order.objects.filter(business_id__in=business_ids, status=Order.Status.CONFIRMED)
    add(OrderLine.objects.filter(order__in=confirmed.filter(confirmed_at__date__gte=start, confirmed_at__date__lte=end))
        .values("order__business_id").annotate(t=Sum(F("quantity") * F("unit_price"))), "order__business_id", "order_value")
    add(OrderLine.objects.filter(order__in=confirmed.filter(confirmed_at__date__gte=start, confirmed_at__date__lte=end))
        .values("order__business_id").annotate(t=Sum("quantity")), "order__business_id", "pieces_ordered")
    add(OrderLine.objects.filter(order__in=confirmed).values("order__business_id").annotate(t=Sum("quantity")), "order__business_id", "_ordered_all")
    add(ShipmentLine.objects.filter(order_line__order__in=confirmed).values("order_line__order__business_id").annotate(t=Sum("quantity")),
        "order_line__order__business_id", "_shipped_all")
    add(SalesReturnLine.objects.filter(order_line__order__in=confirmed).values("order_line__order__business_id").annotate(t=Sum("quantity")),
        "order_line__order__business_id", "_returned_all")

    figures = {}
    for bid, r in result.items():
        figures[bid] = {
            "units_invoiced": int(r["units_invoiced"]),
            "units_credited": int(r["units_credited"]),
            "units_sold": int(r["units_invoiced"] - r["units_credited"]),
            "gross_invoiced": money(r["gross_invoiced"]),
            "credit_notes": money(r["credit_notes"]),
            "net_sales": money(r["gross_invoiced"] - r["credit_notes"]),
            "cash_collected": money(r["cash_collected"]),
            "receivables": money(r["_inv_to_date"] - r["_cred_to_date"] - r["_alloc_to_date"]),
            "advances": money(r["_paid_to_date"] - r["_alloc_of_paid"]),
            "order_value": money(r["order_value"]),
            "pieces_ordered": int(r["pieces_ordered"]),
            "pieces_pending": int(max(r["_ordered_all"] - (r["_shipped_all"] - r["_returned_all"]), 0)),
        }
    return figures


def order_sales_summary(order) -> dict:
    state = billing_state(order)
    invoices = list(order.invoices.select_related("business__company", "order", "buyer"))
    invoiced_value = money(sum((i.total for i in invoices), ZERO))
    credited_value = money(sum((invoice_credits(i) for i in invoices), ZERO))
    paid = money(sum((invoice_paid(i) for i in invoices), ZERO))
    ordered_qty = sum(l.quantity for l in order.lines.all())
    ordered_value = money(sum((l.quantity * l.unit_price for l in order.lines.all()), ZERO))
    delivered = sum(s["delivered"] for s in state.values())
    return {
        "currency": order.business.company.currency,
        "ordered_quantity": ordered_qty,
        "ordered_value": money_str(ordered_value),
        "delivered_quantity": delivered,
        "invoiced_quantity": sum(s["invoiced"] for s in state.values()),
        "credited_quantity": sum(s["credited"] for s in state.values()),
        "invoiceable_quantity": sum(s["invoiceable"] for s in state.values()),
        "pending_quantity": max(ordered_qty - delivered, 0),
        "invoiced_value": money_str(invoiced_value),
        "credited_value": money_str(credited_value),
        "net_invoiced_value": money_str(invoiced_value - credited_value),
        "paid": money_str(paid),
        "balance": money_str(invoiced_value - credited_value - paid),
        "lines": [
            {"order_line": s["line"].id, "label": s["line"].label(), "ordered": s["line"].quantity, "delivered": s["delivered"],
             "invoiced": s["invoiced"], "credited": s["credited"], "invoiceable": s["invoiceable"]}
            for s in state.values()
        ],
        "invoices": [invoice_payload(i) for i in invoices],
    }

# ========================================================================
# INVOICES & PAYMENTS: BUSINESS RULES END
# ========================================================================
