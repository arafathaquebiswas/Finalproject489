# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q

from core.money import MoneyField


class CashEntry(models.Model):
    """The cashbook. Financing (capital, withdrawals, loans) is kept apart from trading."""

    class Kind(models.TextChoices):
        OWNER_CONTRIBUTION = "OWNER_CONTRIBUTION", "Owner contribution"
        PARTNER_CONTRIBUTION = "PARTNER_CONTRIBUTION", "Partner contribution"
        OWNER_WITHDRAWAL = "OWNER_WITHDRAWAL", "Owner withdrawal"
        LOAN_RECEIVED = "LOAN_RECEIVED", "Loan received"
        LOAN_REPAYMENT = "LOAN_REPAYMENT", "Loan repayment"
        CUSTOMER_RECEIPT = "CUSTOMER_RECEIPT", "Customer receipt"
        SUPPLIER_PAYMENT = "SUPPLIER_PAYMENT", "Supplier payment"
        EXPENSE_PAYMENT = "EXPENSE_PAYMENT", "Expense paid"

    class Direction(models.TextChoices):
        IN = "IN", "Money in"
        OUT = "OUT", "Money out"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="cash_entries")
    entry_date = models.DateField()
    kind = models.CharField(max_length=24, choices=Kind.choices)
    direction = models.CharField(max_length=3, choices=Direction.choices)
    amount = MoneyField()
    description = models.CharField(max_length=300, blank=True)
    counterparty = models.CharField(max_length=200, blank=True)
    source_type = models.CharField(max_length=30, blank=True)
    source_id = models.PositiveBigIntegerField(null=True, blank=True)
    reversal_of = models.OneToOneField("self", null=True, blank=True, on_delete=models.PROTECT, related_name="reversal")
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["entry_date", "id"]
        constraints = [
            models.UniqueConstraint(
                fields=["source_type", "source_id"], condition=~Q(source_type="") & Q(reversal_of__isnull=True), name="cash_entry_source_once"
            ),
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="cash_entry_client_ref_unique"),
        ]
        indexes = [models.Index(fields=["business", "entry_date"])]


class Expense(models.Model):
    class Kind(models.TextChoices):
        OPERATING = "OPERATING", "Operating expense"
        DIRECT = "DIRECT", "Direct production cost (order)"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="expenses")
    kind = models.CharField(max_length=10, choices=Kind.choices)
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.PROTECT, related_name="expenses")
    category = models.CharField(max_length=80)
    description = models.CharField(max_length=300, blank=True)
    amount = MoneyField()
    incurred_on = models.DateField()
    paid = models.BooleanField(default=True)
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    # Stable identifier of an imported row (reference column or row fingerprint).
    source_ref = models.CharField(max_length=120, blank=True)
    import_batch = models.ForeignKey("analytics.ImportBatch", null=True, blank=True, on_delete=models.PROTECT, related_name="expenses")
    reversed_at = models.DateTimeField(null=True, blank=True)
    reversed_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    reversal_reason = models.TextField(blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-incurred_on", "-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "source_ref"], condition=~Q(source_ref=""), name="expense_source_ref_unique"),
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="expense_client_ref_unique"),
        ]

# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: DATABASE TABLES END
# ========================================================================
