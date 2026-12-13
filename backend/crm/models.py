# ========================================================================
# BUYERS & MEETINGS: DATABASE TABLES START
# ========================================================================
from django.db import models


class Buyer(models.Model):
    """A buyer organisation. One buyer can buy from several businesses of the company."""

    company = models.ForeignKey("core.Company", on_delete=models.PROTECT, related_name="buyers")
    name = models.CharField(max_length=200)
    contact_name = models.CharField(max_length=150, blank=True)
    email = models.EmailField(blank=True)
    phone = models.CharField(max_length=40, blank=True)
    address = models.TextField(blank=True)
    country = models.CharField(max_length=80, blank=True)
    created_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["name"]

    def __str__(self):
        return self.name


class BuyerAccount(models.Model):
    """The buyer's relationship with one business: assigned seller, status, next follow-up."""

    class Status(models.TextChoices):
        PROSPECT = "PROSPECT", "Prospect"
        ACTIVE = "ACTIVE", "Active"
        INACTIVE = "INACTIVE", "Inactive"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="buyer_accounts")
    buyer = models.ForeignKey(Buyer, on_delete=models.PROTECT, related_name="accounts")
    assigned_seller = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.ACTIVE)
    next_follow_up = models.DateField(null=True, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["buyer__name"]
        constraints = [models.UniqueConstraint(fields=["business", "buyer"], name="buyer_account_unique")]


class BuyerNote(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="+")
    buyer = models.ForeignKey(Buyer, on_delete=models.CASCADE, related_name="notes")
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.SET_NULL, related_name="notes")
    meeting = models.ForeignKey("crm.Meeting", null=True, blank=True, on_delete=models.SET_NULL, related_name="notes")
    author = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    body = models.TextField()
    follow_up_date = models.DateField(null=True, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-id"]


class Meeting(models.Model):
    class Status(models.TextChoices):
        REQUESTED = "REQUESTED", "Requested"
        BOOKED = "BOOKED", "Booked"
        DECLINED = "DECLINED", "Declined"
        CANCELLED = "CANCELLED", "Cancelled"
        COMPLETED = "COMPLETED", "Completed"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="meetings")
    buyer = models.ForeignKey(Buyer, on_delete=models.PROTECT, related_name="meetings")
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.SET_NULL, related_name="meetings")
    title = models.CharField(max_length=200)
    agenda = models.TextField(blank=True)
    location = models.CharField(max_length=300, blank=True)
    starts_at = models.DateTimeField()
    ends_at = models.DateTimeField()
    timezone = models.CharField(max_length=64, default="Asia/Dhaka")
    status = models.CharField(max_length=10, choices=Status.choices)
    requested_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    organiser = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    reminder_minutes = models.PositiveIntegerField(default=30)
    reminder_sent_at = models.DateTimeField(null=True, blank=True)
    outcome = models.TextField(blank=True)
    next_action = models.TextField(blank=True)
    next_action_date = models.DateField(null=True, blank=True)
    status_reason = models.TextField(blank=True)
    version = models.PositiveIntegerField(default=1)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["starts_at"]
        indexes = [models.Index(fields=["status", "starts_at"])]


class MeetingParticipant(models.Model):
    class Response(models.TextChoices):
        PENDING = "PENDING"
        ACCEPTED = "ACCEPTED"
        DECLINED = "DECLINED"

    meeting = models.ForeignKey(Meeting, on_delete=models.CASCADE, related_name="participants")
    user = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="meeting_participations")
    response = models.CharField(max_length=10, choices=Response.choices, default=Response.PENDING)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["meeting", "user"], name="meeting_participant_unique")]

# ========================================================================
# BUYERS & MEETINGS: DATABASE TABLES END
# ========================================================================
