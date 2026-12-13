# ========================================================================
# PRODUCTION & DISPATCH: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q

STAGES = ["CUTTING", "SEWING", "FINISHING", "PACKING"]


class Job(models.Model):
    class Status(models.TextChoices):
        OPEN = "OPEN", "Not started"
        IN_PROGRESS = "IN_PROGRESS", "In production"
        COMPLETED = "COMPLETED", "Packed"
        CANCELLED = "CANCELLED", "Cancelled"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="jobs")
    order = models.OneToOneField("orders.Order", on_delete=models.PROTECT, related_name="job")
    number = models.CharField(max_length=30)
    status = models.CharField(max_length=12, choices=Status.choices, default=Status.OPEN)
    assigned_to = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["-id"]


class JobLine(models.Model):
    job = models.ForeignKey(Job, on_delete=models.CASCADE, related_name="lines")
    order_line = models.OneToOneField("orders.OrderLine", on_delete=models.PROTECT, related_name="job_line")
    quantity = models.PositiveIntegerField()

    class Meta:
        ordering = ["id"]


class StageEntry(models.Model):
    class Stage(models.TextChoices):
        CUTTING = "CUTTING", "Cutting"
        SEWING = "SEWING", "Sewing"
        FINISHING = "FINISHING", "Finishing"
        PACKING = "PACKING", "Packing"

    job_line = models.ForeignKey(JobLine, on_delete=models.CASCADE, related_name="stage_entries")
    stage = models.CharField(max_length=10, choices=Stage.choices)
    quantity = models.PositiveIntegerField()
    note = models.TextField(blank=True)
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    recorded_at = models.DateTimeField(auto_now_add=True)
    client_ref = models.CharField(max_length=64, blank=True)

    class Meta:
        ordering = ["id"]
        constraints = [
            models.UniqueConstraint(fields=["recorded_by", "client_ref"], condition=~Q(client_ref=""), name="stage_entry_client_ref_unique"),
        ]


class Shipment(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="shipments")
    order = models.ForeignKey("orders.Order", on_delete=models.PROTECT, related_name="shipments")
    number = models.CharField(max_length=30)
    dispatched_on = models.DateField()
    dispatched_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    carrier = models.CharField(max_length=120, blank=True)
    tracking = models.CharField(max_length=120, blank=True)
    note = models.TextField(blank=True)
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["dispatched_on", "id"]
        constraints = [
            models.UniqueConstraint(fields=["order", "client_ref"], condition=~Q(client_ref=""), name="shipment_client_ref_unique"),
        ]


class ShipmentLine(models.Model):
    shipment = models.ForeignKey(Shipment, on_delete=models.CASCADE, related_name="lines")
    order_line = models.ForeignKey("orders.OrderLine", on_delete=models.PROTECT, related_name="shipment_lines")
    quantity = models.PositiveIntegerField()


class SalesReturn(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="sales_returns")
    order = models.ForeignKey("orders.Order", on_delete=models.PROTECT, related_name="returns")
    shipment = models.ForeignKey(Shipment, null=True, blank=True, on_delete=models.PROTECT, related_name="returns")
    number = models.CharField(max_length=30)
    returned_on = models.DateField()
    reason = models.TextField()
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["returned_on", "id"]
        constraints = [
            models.UniqueConstraint(fields=["order", "client_ref"], condition=~Q(client_ref=""), name="return_client_ref_unique"),
        ]


class SalesReturnLine(models.Model):
    sales_return = models.ForeignKey(SalesReturn, on_delete=models.CASCADE, related_name="lines")
    order_line = models.ForeignKey("orders.OrderLine", on_delete=models.PROTECT, related_name="return_lines")
    quantity = models.PositiveIntegerField()

# ========================================================================
# PRODUCTION & DISPATCH: DATABASE TABLES END
# ========================================================================
