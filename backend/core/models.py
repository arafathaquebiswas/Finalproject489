# ========================================================================
# COMPANY, USERS & ACCESS: DATABASE TABLES START
# ========================================================================
import uuid
from pathlib import Path

from django.contrib.auth.models import AbstractUser
from django.db import IntegrityError, models, transaction
from django.db.models import Q


class Company(models.Model):
    name = models.CharField(max_length=200)
    currency = models.CharField(max_length=3, default="BDT")
    timezone = models.CharField(max_length=64, default="Asia/Dhaka")
    created_at = models.DateTimeField(auto_now_add=True)

    def __str__(self):
        return self.name


class Business(models.Model):
    company = models.ForeignKey(Company, on_delete=models.PROTECT, related_name="businesses")
    name = models.CharField(max_length=200)
    code = models.CharField(max_length=12, help_text="Short prefix for document numbers, e.g. ALP.")
    is_active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["name"]
        constraints = [models.UniqueConstraint(fields=["company", "code"], name="business_code_unique")]

    def __str__(self):
        return self.name


class User(AbstractUser):
    company = models.ForeignKey(Company, null=True, blank=True, on_delete=models.PROTECT, related_name="users")
    display_name = models.CharField(max_length=150, blank=True)
    phone = models.CharField(max_length=40, blank=True)
    is_main_boss = models.BooleanField(default=False)
    # Set for customer accounts: the buyer organisation this person orders for.
    buyer = models.ForeignKey("crm.Buyer", null=True, blank=True, on_delete=models.PROTECT, related_name="users")
    must_change_password = models.BooleanField(default=False)
    failed_logins = models.PositiveIntegerField(default=0)
    locked_until = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["company"], condition=Q(is_main_boss=True), name="one_main_boss_per_company"),
        ]

    @property
    def is_customer(self) -> bool:
        return self.buyer_id is not None

    @property
    def label(self) -> str:
        return self.display_name or self.username


class Role(models.TextChoices):
    HOLDER = "HOLDER", "Business Holder"
    SELLER = "SELLER", "Seller"
    OPERATIONS = "OPERATIONS", "Operations Staff"


class Membership(models.Model):
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="memberships")
    business = models.ForeignKey(Business, on_delete=models.CASCADE, related_name="memberships")
    role = models.CharField(max_length=20, choices=Role.choices)
    can_verify_safety = models.BooleanField(default=False)
    can_post_imports = models.BooleanField(default=False)
    is_active = models.BooleanField(default=True)
    granted_by = models.ForeignKey(User, null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "business", "role"], name="membership_unique")]


class ApiToken(models.Model):
    """A sign-in on one device. Only the SHA-256 of the token is stored."""

    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="api_tokens")
    key_hash = models.CharField(max_length=64, unique=True)
    label = models.CharField(max_length=100, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    last_used_at = models.DateTimeField(null=True, blank=True)
    expires_at = models.DateTimeField()
    revoked_at = models.DateTimeField(null=True, blank=True)


class AuditEvent(models.Model):
    company = models.ForeignKey(Company, on_delete=models.CASCADE, related_name="audit_events")
    business = models.ForeignKey(Business, null=True, blank=True, on_delete=models.CASCADE, related_name="audit_events")
    actor = models.ForeignKey(User, null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    action = models.CharField(max_length=60)
    target_type = models.CharField(max_length=60, blank=True)
    target_id = models.CharField(max_length=64, blank=True)
    data = models.JSONField(default=dict, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-id"]
        indexes = [models.Index(fields=["company", "created_at"]), models.Index(fields=["business", "created_at"])]


def _upload_path(instance, filename):
    suffix = Path(filename).suffix.lower()[:8]
    where = f"b{instance.business_id}" if instance.business_id else "company"
    return f"c{instance.company_id}/{where}/{instance.purpose.lower()}/{instance.id}{suffix}"


class StoredFile(models.Model):
    class Purpose(models.TextChoices):
        CATALOG = "CATALOG", "Catalogue image"
        ORDER = "ORDER", "Order specification or sample"
        MESSAGE = "MESSAGE", "Chat attachment"
        HAZARD = "HAZARD", "Hazard evidence"
        INSPECTION = "INSPECTION", "Inspection evidence"
        DATASET = "DATASET", "Uploaded workbook"

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    company = models.ForeignKey(Company, on_delete=models.CASCADE, related_name="files")
    business = models.ForeignKey(Business, null=True, blank=True, on_delete=models.CASCADE, related_name="files")
    owner = models.ForeignKey(User, on_delete=models.PROTECT, related_name="files")
    purpose = models.CharField(max_length=20, choices=Purpose.choices)
    file = models.FileField(upload_to=_upload_path, max_length=255)
    original_name = models.CharField(max_length=255)
    content_type = models.CharField(max_length=100)
    size = models.PositiveIntegerField()
    sha256 = models.CharField(max_length=64)
    # The record the file belongs to, set when it is attached ("order", "thread", "hazard", ...).
    ref_type = models.CharField(max_length=30, blank=True)
    ref_id = models.CharField(max_length=64, blank=True)
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["owner", "client_ref"], condition=~Q(client_ref=""), name="file_client_ref_unique"),
        ]


class Sequence(models.Model):
    business = models.ForeignKey(Business, on_delete=models.CASCADE, related_name="sequences")
    name = models.CharField(max_length=30)
    last = models.PositiveIntegerField(default=0)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["business", "name"], name="sequence_unique")]


def next_number(business: Business, name: str, prefix: str) -> str:
    """Next document number such as ALP-ORD-00001. Call inside transaction.atomic()."""
    try:
        with transaction.atomic():
            Sequence.objects.get_or_create(business=business, name=name)
    except IntegrityError:
        pass
    seq = Sequence.objects.select_for_update().get(business=business, name=name)
    seq.last += 1
    seq.save(update_fields=["last"])
    return f"{business.code}-{prefix}-{seq.last:05d}"

# ========================================================================
# COMPANY, USERS & ACCESS: DATABASE TABLES END
# ========================================================================
