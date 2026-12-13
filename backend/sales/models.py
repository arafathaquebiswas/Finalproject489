# ========================================================================
# INVOICES & PAYMENTS: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q

from core.money import MoneyField


class Invoice(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="invoices")
    order = models.ForeignKey("orders.Order", on_delete=models.PROTECT, related_name="invoices")
    buyer = models.ForeignKey("crm.Buyer", on_delete=models.PROTECT, related_name="invoices")
    number = models.CharField(max_length=30)
    issue_date = models.DateField()
    due_date = models.DateField()
    total = MoneyField()
    note = models.TextField(blank=True)
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["issue_date", "id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "number"], name="invoice_number_unique"),
            models.UniqueConstraint(fields=["order", "client_ref"], condition=~Q(client_ref=""), name="invoice_client_ref_unique"),
        ]


class InvoiceLine(models.Model):
    invoice = models.ForeignKey(Invoice, on_delete=models.CASCADE, related_name="lines")
    order_line = models.ForeignKey("orders.OrderLine", on_delete=models.PROTECT, related_name="invoice_lines")
    quantity = models.PositiveIntegerField()
    unit_price = MoneyField()
    amount = MoneyField()


class CustomerPayment(models.Model):
    class Kind(models.TextChoices):
        DEPOSIT = "DEPOSIT", "Deposit / advance"
        PAYMENT = "PAYMENT", "Payment"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="customer_payments")
    buyer = models.ForeignKey("crm.Buyer", on_delete=models.PROTECT, related_name="payments")
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.PROTECT, related_name="payments")
    kind = models.CharField(max_length=10, choices=Kind.choices, default=Kind.PAYMENT)
    amount = MoneyField()
    received_on = models.DateField()
    method = models.CharField(max_length=40, blank=True)
    reference = models.CharField(max_length=100, blank=True)
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["received_on", "id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="customer_payment_client_ref_unique"),
        ]


class PaymentAllocation(models.Model):
    """How much of a payment or advance settles an invoice. One row per pair, so an
    advance is never applied to the same invoice twice."""

    payment = models.ForeignKey(CustomerPayment, on_delete=models.PROTECT, related_name="allocations")
    invoice = models.ForeignKey(Invoice, on_delete=models.PROTECT, related_name="allocations")
    amount = MoneyField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["payment", "invoice"], name="allocation_unique")]


class CreditNote(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="credit_notes")
    invoice = models.ForeignKey(Invoice, on_delete=models.PROTECT, related_name="credit_notes")
    number = models.CharField(max_length=30)
    issued_on = models.DateField()
    amount = MoneyField()
    reason = models.TextField()
    sales_return = models.ForeignKey("production.SalesReturn", null=True, blank=True, on_delete=models.PROTECT, related_name="credit_notes")
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["issued_on", "id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "number"], name="credit_note_number_unique"),
            models.UniqueConstraint(fields=["invoice", "client_ref"], condition=~Q(client_ref=""), name="credit_note_client_ref_unique"),
        ]


class CreditNoteLine(models.Model):
    credit_note = models.ForeignKey(CreditNote, on_delete=models.CASCADE, related_name="lines")
    order_line = models.ForeignKey("orders.OrderLine", on_delete=models.PROTECT, related_name="credit_lines")
    quantity = models.PositiveIntegerField()
    unit_price = MoneyField()
    amount = MoneyField()

# ========================================================================
# INVOICES & PAYMENTS: DATABASE TABLES END
# ========================================================================
