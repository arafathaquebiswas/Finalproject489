# ========================================================================
# STOCK & PURCHASING: BUSINESS RULES START
# ========================================================================
"""Purchasing, goods received, material issues, supplier payments and stock."""

from datetime import timedelta
from decimal import Decimal

from django.db import IntegrityError, transaction
from django.db.models import Sum

from core.api import as_date, as_int, company_today, fail, get_or_404, iso, user_brief
from core.audit import audit
from core.money import ZERO, money, money_str, qty, qty_str

from .models import (
    GoodsReceipt, GoodsReceiptLine, Item, Location, MaterialIssue, MaterialIssueLine, StockMovement, Supplier,
    SupplierBill, SupplierBillLine, SupplierPayment, Unit,
)

UNIT_WORDS = {Unit.METRE: "metres", Unit.KG: "kilograms", Unit.PIECE: "pieces"}


def checked_quantity(item: Item, unit, quantity, where: str) -> Decimal:
    if unit not in (None, "") and unit != item.unit:
        fail(f"{where}: {item.name} is counted in {UNIT_WORDS[item.unit]}, not {UNIT_WORDS.get(unit, unit)}.", "lines")
    try:
        q = qty(quantity)
    except ValueError:
        fail(f"{where}: enter a quantity.", "lines")
    if q <= 0:
        fail(f"{where}: the quantity must be more than zero.", "lines")
    if item.unit == Unit.PIECE and q != q.to_integral_value():
        fail(f"{where}: pieces must be whole numbers.", "lines")
    return q


def on_hand(business_id, item_id, location_id=None) -> Decimal:
    qs = StockMovement.objects.filter(business_id=business_id, item_id=item_id)
    if location_id:
        qs = qs.filter(location_id=location_id)
    return qs.aggregate(total=Sum("quantity"))["total"] or ZERO


def average_cost(item: Item) -> Decimal | None:
    """Weighted average cost of everything received for the item (full precision)."""
    total_qty, total_value = ZERO, ZERO
    for m in StockMovement.objects.filter(item=item, kind=StockMovement.Kind.RECEIPT, unit_cost__isnull=False):
        total_qty += m.quantity
        total_value += m.quantity * m.unit_cost
    if total_qty <= 0:
        return None
    return total_value / total_qty


def _item(business, item_id, where) -> Item:
    item = Item.objects.filter(business=business, pk=as_int(item_id, "lines")).first()
    if item is None:
        fail(f"{where}: unknown item.", "lines")
    return item


def _location(business, location_id) -> Location:
    return get_or_404(Location.objects.filter(business=business), pk=as_int(location_id, "location"))


def _lines(data):
    lines = data.get("lines")
    if not isinstance(lines, list) or not lines:
        fail("Add at least one line.", "lines")
    if len(lines) > 200:
        fail("At most 200 lines.", "lines")
    return lines


def create_bill(user, business, data) -> tuple[SupplierBill, bool]:
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = SupplierBill.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    supplier = get_or_404(Supplier.objects.filter(business=business), pk=as_int(data.get("supplier"), "supplier"))
    number = str(data.get("number", "")).strip()
    if not number:
        fail("Enter the supplier's bill number.", "number")
    bill_date = as_date(data.get("bill_date"), "bill_date") or company_today(business.company)
    due_date = as_date(data.get("due_date"), "due_date") or bill_date + timedelta(days=30)
    if due_date < bill_date:
        fail("The due date is before the bill date.", "due_date")
    prepared, total = [], ZERO
    for i, raw in enumerate(_lines(data), 1):
        item = _item(business, raw.get("item"), f"Line {i}")
        q = checked_quantity(item, raw.get("unit"), raw.get("quantity"), f"Line {i}")
        try:
            price = Decimal(str(raw.get("unit_price"))).quantize(Decimal("0.0001"))
        except Exception:
            fail(f"Line {i}: enter the price per {UNIT_WORDS[item.unit][:-1]}.", "lines")
        if price < 0:
            fail(f"Line {i}: the price cannot be negative.", "lines")
        amount = money(q * price)
        total += amount
        prepared.append((item, q, price, amount))
    try:
        with transaction.atomic():
            if SupplierBill.objects.filter(business=business, supplier=supplier, number=number).exists():
                fail("This supplier bill number is already recorded.", "number")
            bill = SupplierBill.objects.create(
                business=business, supplier=supplier, number=number[:60], bill_date=bill_date, due_date=due_date,
                note=str(data.get("note", "")), total=money(total), created_by=user, client_ref=client_ref,
            )
            for item, q, price, amount in prepared:
                SupplierBillLine.objects.create(bill=bill, item=item, quantity=q, unit=item.unit, unit_price=price, amount=amount)
            audit(user, "purchase.bill_recorded", bill, business=business, supplier=supplier.name, number=number, total=bill.total)
    except IntegrityError:
        if client_ref:
            return SupplierBill.objects.get(business=business, client_ref=client_ref), False
        raise
    return bill, True


def bill_paid(bill) -> Decimal:
    return bill.payments.aggregate(t=Sum("amount"))["t"] or ZERO


def bill_payload(bill: SupplierBill, today=None, lines=False) -> dict:
    paid = bill_paid(bill)
    balance = money(bill.total - paid)
    today = today or company_today(bill.business.company)
    status = "PAID" if balance <= 0 else ("OVERDUE" if bill.due_date < today else ("PART_PAID" if paid > 0 else "OPEN"))
    data = {
        "id": bill.id,
        "business": bill.business_id,
        "supplier": {"id": bill.supplier_id, "name": bill.supplier.name},
        "number": bill.number,
        "bill_date": iso(bill.bill_date),
        "due_date": iso(bill.due_date),
        "total": money_str(bill.total),
        "paid": money_str(paid),
        "balance": money_str(balance),
        "status": status,
        "note": bill.note,
    }
    if lines:
        data["lines"] = [
            {"item": l.item_id, "item_name": l.item.name, "quantity": qty_str(l.quantity), "unit": l.unit,
             "unit_price": str(l.unit_price), "amount": money_str(l.amount)}
            for l in bill.lines.select_related("item")
        ]
        data["payments"] = [payment_payload(p) for p in bill.payments.all()]
        data["receipts"] = [{"id": r.id, "received_on": iso(r.received_on)} for r in bill.receipts.all()]
    return data


def receive(user, business, data) -> tuple[GoodsReceipt, bool]:
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = GoodsReceipt.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    location = _location(business, data.get("location"))
    bill = None
    if data.get("bill"):
        bill = get_or_404(SupplierBill.objects.filter(business=business), pk=as_int(data["bill"], "bill"))
    supplier = bill.supplier if bill else None
    if supplier is None and data.get("supplier"):
        supplier = get_or_404(Supplier.objects.filter(business=business), pk=as_int(data["supplier"], "supplier"))
    bill_prices = {l.item_id: l.unit_price for l in bill.lines.all()} if bill else {}
    prepared = []
    for i, raw in enumerate(_lines(data), 1):
        item = _item(business, raw.get("item"), f"Line {i}")
        q = checked_quantity(item, raw.get("unit"), raw.get("quantity"), f"Line {i}")
        cost = raw.get("unit_cost")
        if cost in (None, ""):
            cost = bill_prices.get(item.id)
        if cost is None:
            fail(f"Line {i}: enter the cost per {UNIT_WORDS[item.unit][:-1]} or choose the supplier bill.", "lines")
        cost = Decimal(str(cost)).quantize(Decimal("0.0001"))
        if cost < 0:
            fail(f"Line {i}: the cost cannot be negative.", "lines")
        prepared.append((item, q, cost))
    try:
        with transaction.atomic():
            receipt = GoodsReceipt.objects.create(
                business=business, supplier=supplier, bill=bill, location=location,
                received_on=as_date(data.get("received_on"), "received_on") or company_today(business.company),
                received_by=user, note=str(data.get("note", "")), client_ref=client_ref,
            )
            for item, q, cost in prepared:
                line = GoodsReceiptLine.objects.create(receipt=receipt, item=item, quantity=q, unit=item.unit, unit_cost=cost)
                StockMovement.objects.create(
                    business=business, location=location, item=item, unit=item.unit, quantity=q, unit_cost=cost,
                    kind=StockMovement.Kind.RECEIPT, source_type="receipt", source_id=receipt.id, source_line=line.id, created_by=user,
                )
    except IntegrityError:
        if client_ref:
            return GoodsReceipt.objects.get(business=business, client_ref=client_ref), False
        raise
    return receipt, True


def issue_to_job(user, business, job, data) -> tuple[MaterialIssue, bool]:
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = MaterialIssue.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    location = _location(business, data.get("location"))
    raw_lines = _lines(data)
    try:
        with transaction.atomic():
            item_ids = sorted({as_int(r.get("item"), "lines") for r in raw_lines})
            list(Item.objects.select_for_update().filter(business=business, pk__in=item_ids))  # serialise issues per item
            issue = MaterialIssue.objects.create(
                business=business, job=job, location=location,
                issued_on=as_date(data.get("issued_on"), "issued_on") or company_today(business.company),
                issued_by=user, note=str(data.get("note", "")), client_ref=client_ref,
            )
            for i, raw in enumerate(raw_lines, 1):
                item = _item(business, raw.get("item"), f"Line {i}")
                if item.kind == Item.Kind.FINISHED:
                    fail(f"Line {i}: finished garments are dispatched, not issued to production.", "lines")
                q = checked_quantity(item, raw.get("unit"), raw.get("quantity"), f"Line {i}")
                available = on_hand(business.id, item.id, location.id)
                if q > available:
                    fail(f"Line {i}: only {qty_str(available)} {UNIT_WORDS[item.unit]} of {item.name} at {location.name}.", "lines")
                cost = average_cost(item)
                if cost is None:
                    fail(f"Line {i}: no cost is recorded for {item.name}. Record the goods receipt first.", "lines")
                cost = cost.quantize(Decimal("0.0001"))
                line = MaterialIssueLine.objects.create(issue=issue, item=item, quantity=q, unit=item.unit, unit_cost=cost, amount=money(q * cost))
                StockMovement.objects.create(
                    business=business, location=location, item=item, unit=item.unit, quantity=-q, unit_cost=cost,
                    kind=StockMovement.Kind.ISSUE, job=job, source_type="issue", source_id=issue.id, source_line=line.id, created_by=user,
                )
    except IntegrityError:
        if client_ref:
            return MaterialIssue.objects.get(business=business, client_ref=client_ref), False
        raise
    return issue, True


def pay_supplier(user, business, data) -> tuple[SupplierPayment, bool]:
    from finance.services import post_cash

    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = SupplierPayment.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    supplier = get_or_404(Supplier.objects.filter(business=business), pk=as_int(data.get("supplier"), "supplier"))
    try:
        amount = money(data.get("amount"))
    except ValueError:
        fail("Enter the amount paid.", "amount")
    if amount <= 0:
        fail("The amount must be more than zero.", "amount")
    try:
        with transaction.atomic():
            bill = None
            if data.get("bill"):
                bill = get_or_404(SupplierBill.objects.select_for_update().filter(business=business, supplier=supplier), pk=as_int(data["bill"], "bill"))
                balance = bill.total - bill_paid(bill)
                if amount > balance:
                    fail(f"The bill has only {money_str(balance)} left to pay.", "amount")
            payment = SupplierPayment.objects.create(
                business=business, supplier=supplier, bill=bill, amount=amount,
                paid_on=as_date(data.get("paid_on"), "paid_on") or company_today(business.company),
                method=str(data.get("method", ""))[:40], reference=str(data.get("reference", ""))[:100],
                recorded_by=user, client_ref=client_ref,
            )
            post_cash(business, "SUPPLIER_PAYMENT", amount, payment.paid_on, f"Payment to {supplier.name}" + (f" for bill {bill.number}" if bill else ""),
                      user, source_type="supplier_payment", source_id=payment.id, counterparty=supplier.name)
            audit(user, "purchase.supplier_paid", payment, business=business, supplier=supplier.name, amount=amount, bill=bill.number if bill else None)
    except IntegrityError:
        if client_ref:
            return SupplierPayment.objects.get(business=business, client_ref=client_ref), False
        raise
    return payment, True


def payment_payload(p: SupplierPayment) -> dict:
    return {
        "id": p.id,
        "supplier": {"id": p.supplier_id, "name": p.supplier.name},
        "bill": p.bill_id,
        "amount": money_str(p.amount),
        "paid_on": iso(p.paid_on),
        "method": p.method,
        "reference": p.reference,
        "recorded_by": user_brief(p.recorded_by),
    }


def item_payload(i: Item) -> dict:
    return {"id": i.id, "business": i.business_id, "sku": i.sku, "name": i.name, "kind": i.kind, "unit": i.unit,
            "unit_label": UNIT_WORDS[i.unit], "garment": i.garment_id, "colour": i.colour, "size": i.size}


def movement_payload(m: StockMovement) -> dict:
    return {
        "id": m.id,
        "item": {"id": m.item_id, "name": m.item.name},
        "location": {"id": m.location_id, "name": m.location.name},
        "quantity": qty_str(m.quantity),
        "unit": m.unit,
        "kind": m.kind,
        "kind_label": m.get_kind_display(),
        "unit_cost": str(m.unit_cost) if m.unit_cost is not None else None,
        "job": m.job_id,
        "source": f"{m.source_type}:{m.source_id}",
        "created_by": user_brief(m.created_by),
        "created_at": iso(m.created_at),
    }


def stock_balances(business_ids, location_id=None, kind=None):
    qs = StockMovement.objects.filter(business_id__in=business_ids)
    if location_id:
        qs = qs.filter(location_id=location_id)
    if kind:
        qs = qs.filter(item__kind=kind)
    rows = (
        qs.values("business_id", "item_id", "item__name", "item__sku", "item__kind", "unit", "location_id", "location__name")
        .annotate(on_hand=Sum("quantity"))
        .order_by("business_id", "item__kind", "item__name", "location__name")
    )
    return [
        {
            "business": r["business_id"],
            "item": {"id": r["item_id"], "name": r["item__name"], "sku": r["item__sku"], "kind": r["item__kind"]},
            "location": {"id": r["location_id"], "name": r["location__name"]},
            "unit": r["unit"],
            "unit_label": UNIT_WORDS[r["unit"]],
            "on_hand": qty_str(r["on_hand"]),
        }
        for r in rows
    ]

# ========================================================================
# STOCK & PURCHASING: BUSINESS RULES END
# ========================================================================
