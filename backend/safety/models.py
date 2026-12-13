# ========================================================================
# SAFETY: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q


class Category(models.TextChoices):
    FIRE = "FIRE", "Fire safety"
    ELECTRICAL = "ELECTRICAL", "Electrical"


class Equipment(models.Model):
    """A piece of critical equipment. Its QR label carries `qr_payload`."""

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="equipment")
    code = models.CharField(max_length=40)
    name = models.CharField(max_length=150)
    category = models.CharField(max_length=12, choices=Category.choices)
    location = models.CharField(max_length=200)
    is_active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["business_id", "code"]
        constraints = [models.UniqueConstraint(fields=["business", "code"], name="equipment_code_unique")]

    @property
    def qr_payload(self) -> str:
        return f"SAFESTITCH:EQ:{self.business.code}:{self.code}"


class ChecklistVersion(models.Model):
    category = models.CharField(max_length=12, choices=Category.choices)
    version = models.PositiveIntegerField()
    title = models.CharField(max_length=150)
    items = models.JSONField()
    is_current = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["category", "-version"]
        constraints = [
            models.UniqueConstraint(fields=["category", "version"], name="checklist_version_unique"),
            models.UniqueConstraint(fields=["category"], condition=Q(is_current=True), name="checklist_one_current"),
        ]


class Inspection(models.Model):
    class Result(models.TextChoices):
        PASS = "PASS", "Passed"
        FAIL = "FAIL", "Failed"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="inspections")
    equipment = models.ForeignKey(Equipment, on_delete=models.PROTECT, related_name="inspections")
    checklist = models.ForeignKey(ChecklistVersion, on_delete=models.PROTECT, related_name="inspections")
    inspector = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="inspections")
    client_uuid = models.UUIDField(unique=True)
    performed_at = models.DateTimeField()
    received_at = models.DateTimeField(auto_now_add=True)
    result = models.CharField(max_length=4, choices=Result.choices)
    critical_failures = models.PositiveIntegerField(default=0)
    notes = models.TextField(blank=True)

    class Meta:
        ordering = ["-performed_at"]
        indexes = [models.Index(fields=["business", "performed_at"])]


class InspectionItem(models.Model):
    class Result(models.TextChoices):
        PASS = "PASS", "Pass"
        FAIL = "FAIL", "Fail"
        NA = "NA", "Not applicable"

    inspection = models.ForeignKey(Inspection, on_delete=models.CASCADE, related_name="items")
    key = models.CharField(max_length=40)
    text = models.CharField(max_length=300)
    critical = models.BooleanField(default=False)
    result = models.CharField(max_length=4, choices=Result.choices)
    note = models.TextField(blank=True)
    photo = models.ForeignKey("core.StoredFile", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")

    class Meta:
        ordering = ["id"]
        constraints = [models.UniqueConstraint(fields=["inspection", "key"], name="inspection_item_unique")]


class Hazard(models.Model):
    class Severity(models.TextChoices):
        LOW = "LOW", "Low"
        MEDIUM = "MEDIUM", "Medium"
        HIGH = "HIGH", "High"
        CRITICAL = "CRITICAL", "Critical"

    class Status(models.TextChoices):
        REPORTED = "REPORTED", "Reported"
        ASSIGNED = "ASSIGNED", "Assigned"
        RESOLVED = "RESOLVED", "Resolved"
        VERIFIED = "VERIFIED", "Verified"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="hazards")
    number = models.CharField(max_length=40)
    title = models.CharField(max_length=200)
    description = models.TextField(blank=True)
    location = models.CharField(max_length=200)
    severity = models.CharField(max_length=8, choices=Severity.choices)
    status = models.CharField(max_length=8, choices=Status.choices, default=Status.REPORTED)
    client_uuid = models.UUIDField(null=True, blank=True, unique=True)
    reported_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    reported_at = models.DateTimeField(auto_now_add=True)
    owner = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="owned_hazards")
    due_date = models.DateField(null=True, blank=True)
    assigned_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    assigned_at = models.DateTimeField(null=True, blank=True)
    resolved_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    resolved_at = models.DateTimeField(null=True, blank=True)
    resolution_note = models.TextField(blank=True)
    verified_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    verified_at = models.DateTimeField(null=True, blank=True)
    verification_note = models.TextField(blank=True)
    times_returned = models.PositiveIntegerField(default=0)
    equipment = models.ForeignKey(Equipment, null=True, blank=True, on_delete=models.PROTECT, related_name="hazards")
    inspection = models.ForeignKey(Inspection, null=True, blank=True, on_delete=models.PROTECT, related_name="hazards")
    inspection_item = models.OneToOneField(
        InspectionItem, null=True, blank=True, on_delete=models.PROTECT, related_name="hazard"
    )
    overdue_notified_for = models.DateField(null=True, blank=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["-reported_at"]
        indexes = [models.Index(fields=["business", "status"]), models.Index(fields=["status", "due_date"])]
        constraints = [
            models.UniqueConstraint(fields=["business", "number"], name="hazard_number_unique"),
            # The person who fixed a hazard can never be the one who verifies the fix.
            models.CheckConstraint(
                condition=Q(verified_by__isnull=True) | ~Q(verified_by=models.F("resolved_by")),
                name="hazard_verifier_not_resolver",
            ),
        ]

    OPEN = (Status.REPORTED, Status.ASSIGNED, Status.RESOLVED)


class HazardEvent(models.Model):
    class Kind(models.TextChoices):
        REPORTED = "REPORTED"
        ASSIGNED = "ASSIGNED"
        RESOLVED = "RESOLVED"
        VERIFIED = "VERIFIED"
        RETURNED = "RETURNED"

    hazard = models.ForeignKey(Hazard, on_delete=models.CASCADE, related_name="events")
    actor = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    kind = models.CharField(max_length=10, choices=Kind.choices)
    from_status = models.CharField(max_length=8, blank=True)
    to_status = models.CharField(max_length=8)
    note = models.TextField(blank=True)
    evidence = models.JSONField(default=list, blank=True)  # ids of StoredFile photos
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["id"]

# ========================================================================
# SAFETY: DATABASE TABLES END
# ========================================================================
