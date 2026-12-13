# ========================================================================
# NOTIFICATIONS: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.utils import timezone


class Category(models.TextChoices):
    ORDERS = "ORDERS", "New orders"
    DECISIONS = "DECISIONS", "Order decisions and revisions"
    MESSAGES = "MESSAGES", "Messages"
    CALLS = "CALLS", "Calls"
    MEETINGS = "MEETINGS", "Meetings"
    DELIVERIES = "DELIVERIES", "Deliveries"
    HAZARDS = "HAZARDS", "Critical hazards and safety"


class NotificationEvent(models.Model):
    """The business event, stored before anything is delivered. `key` makes it unique."""

    key = models.CharField(max_length=160, unique=True)
    company = models.ForeignKey("core.Company", on_delete=models.CASCADE, related_name="+")
    business = models.ForeignKey("core.Business", null=True, blank=True, on_delete=models.CASCADE, related_name="+")
    category = models.CharField(max_length=20, choices=Category.choices)
    title = models.CharField(max_length=200)
    body = models.TextField(blank=True)
    target_type = models.CharField(max_length=30)
    target_id = models.CharField(max_length=64)
    data = models.JSONField(default=dict, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)


class Notification(models.Model):
    """One inbox entry for one recipient."""

    event = models.ForeignKey(NotificationEvent, on_delete=models.CASCADE, related_name="notifications")
    recipient = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="notifications")
    category = models.CharField(max_length=20, choices=Category.choices)
    title = models.CharField(max_length=200)
    body = models.TextField(blank=True)
    target_type = models.CharField(max_length=30)
    target_id = models.CharField(max_length=64)
    business = models.ForeignKey("core.Business", null=True, blank=True, on_delete=models.CASCADE, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)
    read_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-id"]
        constraints = [models.UniqueConstraint(fields=["event", "recipient"], name="one_notification_per_recipient")]
        indexes = [models.Index(fields=["recipient", "read_at"])]


class Preference(models.Model):
    user = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="notification_preferences")
    category = models.CharField(max_length=20, choices=Category.choices)
    inbox_enabled = models.BooleanField(default=True)
    push_enabled = models.BooleanField(default=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["user", "category"], name="preference_unique")]


class Device(models.Model):
    user = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="devices")
    token = models.CharField(max_length=512, unique=True)
    platform = models.CharField(max_length=20, default="android")
    created_at = models.DateTimeField(auto_now_add=True)
    last_seen_at = models.DateTimeField(default=timezone.now)


class PushDelivery(models.Model):
    class Status(models.TextChoices):
        PENDING = "PENDING"
        SENT = "SENT"
        FAILED = "FAILED"
        SKIPPED = "SKIPPED"

    notification = models.ForeignKey(Notification, on_delete=models.CASCADE, related_name="push_deliveries")
    device = models.ForeignKey(Device, on_delete=models.CASCADE, related_name="push_deliveries")
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.PENDING)
    attempts = models.PositiveIntegerField(default=0)
    next_attempt_at = models.DateTimeField(default=timezone.now)
    last_error = models.TextField(blank=True)
    sent_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["notification", "device"], name="one_push_per_device")]
        indexes = [models.Index(fields=["status", "next_attempt_at"])]

# ========================================================================
# NOTIFICATIONS: DATABASE TABLES END
# ========================================================================
