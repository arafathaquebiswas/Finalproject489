# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: BUSINESS RULES START
# ========================================================================
"""Cashbook entries, capital and loans, expenses, and corrections by reversal."""

from django.db import IntegrityError, transaction
from django.utils import timezone

from core.api import as_date, as_int, company_today, fail, get_or_404, iso, user_brief
from core.audit import audit
from core.money import money, money_str

from .models import CashEntry, Expense

K = CashEntry.Kind
DIRECTION = {
    K.OWNER_CONTRIBUTION: CashEntry.Direction.IN,
    K.PARTNER_CONTRIBUTION: CashEntry.Direction.IN,
    K.OWNER_WITHDRAWAL: CashEntry.Direction.OUT,
    K.LOAN_RECEIVED: CashEntry.Direction.IN,
    K.LOAN_REPAYMENT: CashEntry.Direction.OUT,
    K.CUSTOMER_RECEIPT: CashEntry.Direction.IN,
    K.SUPPLIER_PAYMENT: CashEntry.Direction.OUT,
    K.EXPENSE_PAYMENT: CashEntry.Direction.OUT,
}
FINANCING = {K.OWNER_CONTRIBUTION, K.PARTNER_CONTRIBUTION, K.OWNER_WITHDRAWAL, K.LOAN_RECEIVED, K.LOAN_REPAYMENT}
CAPITAL = {K.OWNER_CONTRIBUTION, K.PARTNER_CONTRIBUTION, K.OWNER_WITHDRAWAL}


def post_cash(business, kind, amount, entry_date, description, user, source_type="", source_id=None, counterparty="", client_ref=""):
    return CashEntry.objects.create(
        business=business, entry_date=entry_date, kind=kind, direction=DIRECTION[kind], amount=money(amount),
        description=description[:300], counterparty=counterparty[:200], source_type=source_type, source_id=source_id,
        recorded_by=user, client_ref=client_ref,
    )


def record_financing(user, business, data) -> tuple[CashEntry, bool]:
    kind = data.get("kind")
    if kind not in FINANCING:
        fail("Choose a contribution, withdrawal, loan received or loan repayment.", "kind")
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = CashEntry.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    try:
        amount = money(data.get("amount"))
    except ValueError:
        fail("Enter the amount.", "amount")
    if amount <= 0:
        fail("The amount must be more than zero.", "amount")
    try:
        with transaction.atomic():
            entry = post_cash(
                business, kind, amount, as_date(data.get("entry_date"), "entry_date") or company_today(business.company),
                str(data.get("description", "")) or K(kind).label, user, counterparty=str(data.get("counterparty", "")), client_ref=client_ref,
            )
            audit(user, "finance.cash_recorded", entry, business=business, kind=kind, amount=amount)
    except IntegrityError:
        if client_ref:
            return CashEntry.objects.get(business=business, client_ref=client_ref), False
        raise
    return entry, True


def reverse_cash(user, entry: CashEntry, reason: str) -> CashEntry:
    """Correct a manual cash entry with an opposite entry; the original is never edited."""
    reason = (reason or "").strip()
    if not reason:
        fail("Give the reason for the correction.", "reason")
    if entry.source_type:
        fail("This entry comes from a payment record; correct the payment instead.")
    with transaction.atomic():
        entry = CashEntry.objects.select_for_update().get(pk=entry.pk)
        if entry.reversal_of_id or hasattr(entry, "reversal"):
            fail("This entry has already been reversed.")
        opposite = CashEntry.Direction.OUT if entry.direction == CashEntry.Direction.IN else CashEntry.Direction.IN
        reversal = CashEntry.objects.create(
            business=entry.business, entry_date=company_today(entry.business.company), kind=entry.kind, direction=opposite,
            amount=entry.amount, description=f"Reversal: {reason}"[:300], counterparty=entry.counterparty,
            reversal_of=entry, recorded_by=user,
        )
        audit(user, "finance.correction", entry, business=entry.business, reversal=reversal.id, amount=entry.amount, reason=reason)
    return reversal


def record_expense(user, business, data, import_batch=None) -> tuple[Expense, bool]:
    from orders.models import Order

    kind = data.get("kind") or Expense.Kind.OPERATING
    if kind not in Expense.Kind.values:
        fail("Choose operating expense or direct production cost.", "kind")
    client_ref = str(data.get("client_ref", ""))[:64]
    source_ref = str(data.get("source_ref", ""))[:120]
    if client_ref:
        existing = Expense.objects.filter(business=business, client_ref=client_ref).first()
        if existing:
            return existing, False
    if source_ref:
        existing = Expense.objects.filter(business=business, source_ref=source_ref).first()
        if existing:
            return existing, False
    order = None
    if kind == Expense.Kind.DIRECT:
        order = get_or_404(Order.objects.filter(business=business, status=Order.Status.CONFIRMED), pk=as_int(data.get("order"), "order"))
    try:
        amount = money(data.get("amount"))
    except ValueError:
        fail("Enter the amount.", "amount")
    if amount <= 0:
        fail("The amount must be more than zero.", "amount")
    category = str(data.get("category", "")).strip() or ("Production" if order else "General")
    incurred_on = as_date(data.get("incurred_on"), "incurred_on") or company_today(business.company)
    paid = bool(data.get("paid", True))
    try:
        with transaction.atomic():
            expense = Expense.objects.create(
                business=business, kind=kind, order=order, category=category[:80], description=str(data.get("description", ""))[:300],
                amount=amount, incurred_on=incurred_on, paid=paid, recorded_by=user, client_ref=client_ref, source_ref=source_ref,
                import_batch=import_batch,
            )
            if paid:
                post_cash(business, K.EXPENSE_PAYMENT, amount, incurred_on, f"{category}: {expense.description}".strip(": "), user,
                          source_type="expense", source_id=expense.id)
    except IntegrityError:
        if client_ref:
            return Expense.objects.get(business=business, client_ref=client_ref), False
        if source_ref:
            return Expense.objects.get(business=business, source_ref=source_ref), False
        raise
    return expense, True


def reverse_expense(user, expense: Expense, reason: str) -> Expense:
    reason = (reason or "").strip()
    if not reason:
        fail("Give the reason for the correction.", "reason")
    with transaction.atomic():
        expense = Expense.objects.select_for_update().get(pk=expense.pk)
        if expense.reversed_at:
            fail("This expense has already been reversed.")
        expense.reversed_at, expense.reversed_by, expense.reversal_reason = timezone.now(), user, reason
        expense.save(update_fields=["reversed_at", "reversed_by", "reversal_reason"])
        cash = CashEntry.objects.filter(source_type="expense", source_id=expense.id, reversal_of__isnull=True).first()
        if cash and not hasattr(cash, "reversal"):
            CashEntry.objects.create(
                business=expense.business, entry_date=company_today(expense.business.company), kind=cash.kind,
                direction=CashEntry.Direction.IN, amount=cash.amount, description=f"Reversal: {reason}"[:300],
                reversal_of=cash, recorded_by=user, source_type="expense", source_id=expense.id,
            )
        audit(user, "finance.correction", expense, business=expense.business, amount=expense.amount, reason=reason)
    return expense


def cash_payload(e: CashEntry) -> dict:
    return {
        "id": e.id,
        "business": e.business_id,
        "entry_date": iso(e.entry_date),
        "kind": e.kind,
        "kind_label": e.get_kind_display(),
        "direction": e.direction,
        "amount": money_str(e.amount),
        "signed_amount": money_str(e.amount if e.direction == CashEntry.Direction.IN else -e.amount),
        "financing": e.kind in FINANCING,
        "description": e.description,
        "counterparty": e.counterparty,
        "source": f"{e.source_type}:{e.source_id}" if e.source_type else None,
        "reversal_of": e.reversal_of_id,
        "reversed": hasattr(e, "reversal"),
        "recorded_by": user_brief(e.recorded_by),
    }


def expense_payload(x: Expense) -> dict:
    return {
        "id": x.id,
        "business": x.business_id,
        "kind": x.kind,
        "order": {"id": x.order_id, "number": x.order.number} if x.order_id else None,
        "category": x.category,
        "description": x.description,
        "amount": money_str(x.amount),
        "incurred_on": iso(x.incurred_on),
        "paid": x.paid,
        "source_ref": x.source_ref,
        "import_batch": x.import_batch_id,
        "reversed": x.reversed_at is not None,
        "reversal_reason": x.reversal_reason,
        "recorded_by": user_brief(x.recorded_by),
    }

# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: BUSINESS RULES END
# ========================================================================
