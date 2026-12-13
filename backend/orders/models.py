# ========================================================================
# CATALOGUE & ORDERS: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q

from core.money import MoneyField


class Garment(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="garments")
    style_code = models.CharField(max_length=40)
    name = models.CharField(max_length=200)
    description = models.TextField(blank=True)
    category = models.CharField(max_length=80, blank=True)
    sizes = models.JSONField(default=list, blank=True)
    colours = models.JSONField(default=list, blank=True)
    base_price = MoneyField()
    image = models.ForeignKey("core.StoredFile", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    is_active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["style_code"]
        constraints = [models.UniqueConstraint(fields=["business", "style_code"], name="garment_style_unique")]


class Order(models.Model):
    class Status(models.TextChoices):
        PENDING = "PENDING", "Waiting for the seller"
        AWAITING_BUYER = "AWAITING_BUYER", "Waiting for the buyer"
        CONFIRMED = "CONFIRMED", "Confirmed"
        REJECTED = "REJECTED", "Rejected"
        CANCELLED = "CANCELLED", "Cancelled"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="orders")
    buyer = models.ForeignKey("crm.Buyer", on_delete=models.PROTECT, related_name="orders")
    number = models.CharField(max_length=30)
    status = models.CharField(max_length=20, choices=Status.choices, default=Status.PENDING)
    current_revision = models.PositiveIntegerField(default=1)
    confirmed_revision = models.ForeignKey("orders.OrderRevision", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    confirmed_at = models.DateTimeField(null=True, blank=True)
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "number"], name="order_number_unique"),
            models.UniqueConstraint(fields=["created_by", "client_ref"], condition=~Q(client_ref=""), name="order_client_ref_unique"),
        ]

    @property
    def total_quantity(self) -> int:
        return sum(line.quantity for line in self.lines.all())


class OrderRevision(models.Model):
    """A snapshot of offered terms. The seller can only confirm terms the buyer agreed to."""

    class Side(models.TextChoices):
        BUYER = "BUYER"
        SELLER = "SELLER"

    class Status(models.TextChoices):
        PENDING_SELLER = "PENDING_SELLER", "Waiting for the seller"
        PENDING_BUYER = "PENDING_BUYER", "Waiting for the buyer's agreement"
        CONFIRMED = "CONFIRMED", "Confirmed"
        REJECTED = "REJECTED", "Rejected by the seller"
        DECLINED = "DECLINED", "Declined by the buyer"
        SUPERSEDED = "SUPERSEDED", "Replaced by a newer revision"
        CANCELLED = "CANCELLED", "Cancelled"

    order = models.ForeignKey(Order, on_delete=models.CASCADE, related_name="revisions")
    number = models.PositiveIntegerField()
    side = models.CharField(max_length=10, choices=Side.choices)
    proposed_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    lines = models.JSONField()
    total_quantity = models.PositiveIntegerField()
    total_value = MoneyField()
    delivery_date = models.DateField()
    specification = models.TextField(blank=True)
    sample_file = models.ForeignKey("core.StoredFile", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    note = models.TextField(blank=True)
    status = models.CharField(max_length=20, choices=Status.choices)
    buyer_agreed_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    buyer_agreed_at = models.DateTimeField(null=True, blank=True)
    decided_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    decided_at = models.DateTimeField(null=True, blank=True)
    decision_reason = models.TextField(blank=True)
    decision_key = models.CharField(max_length=64, blank=True)
    client_key = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["number"]
        constraints = [
            models.UniqueConstraint(fields=["order", "number"], name="revision_number_unique"),
            models.UniqueConstraint(fields=["order", "client_key"], condition=~Q(client_key=""), name="revision_client_key_unique"),
        ]


class OrderLine(models.Model):
    """Confirmed quantities by style, colour and size, copied from the confirmed revision."""

    order = models.ForeignKey(Order, on_delete=models.CASCADE, related_name="lines")
    garment = models.ForeignKey(Garment, on_delete=models.PROTECT, related_name="+")
    style_code = models.CharField(max_length=40)
    garment_name = models.CharField(max_length=200)
    colour = models.CharField(max_length=60, blank=True)
    size = models.CharField(max_length=30, blank=True)
    quantity = models.PositiveIntegerField()
    unit_price = MoneyField()

    class Meta:
        ordering = ["id"]

    def label(self) -> str:
        parts = [self.style_code, self.colour, self.size]
        return " / ".join(p for p in parts if p)


class OrderEvent(models.Model):
    order = models.ForeignKey(Order, on_delete=models.CASCADE, related_name="events")
    actor = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    kind = models.CharField(max_length=40)
    revision_number = models.PositiveIntegerField(null=True, blank=True)
    message = models.TextField(blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["id"]

# ========================================================================
# CATALOGUE & ORDERS: DATABASE TABLES END
# ========================================================================
