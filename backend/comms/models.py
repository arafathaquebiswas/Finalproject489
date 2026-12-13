# ========================================================================
# MESSAGES & VIDEO CALL: DATABASE TABLES START
# ========================================================================
"""Conversations and calls.

A buyer thread links a buyer's customer accounts with the business's sales staff; an
internal thread is staff only. Messages carry the client's id so a resend after a lost
connection or an app restart is stored once. Calls are LiveKit rooms that only invited
participants receive a token for.
"""

import uuid

from django.db import models
from django.db.models import Q


class Thread(models.Model):
    class Kind(models.TextChoices):
        BUYER = "BUYER", "Buyer conversation"
        INTERNAL = "INTERNAL", "Internal (staff only)"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="threads")
    kind = models.CharField(max_length=10, choices=Kind.choices)
    buyer = models.ForeignKey("crm.Buyer", null=True, blank=True, on_delete=models.PROTECT, related_name="threads")
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.PROTECT, related_name="threads")
    title = models.CharField(max_length=200, blank=True)
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)
    last_message_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-last_message_at", "-id"]
        constraints = [
            models.CheckConstraint(
                condition=Q(kind="INTERNAL", buyer__isnull=True, order__isnull=True) | Q(kind="BUYER", buyer__isnull=False),
                name="thread_kind_fields",
            ),
            # One general conversation per buyer and business, and one per order.
            models.UniqueConstraint(
                fields=["business", "buyer"], condition=Q(kind="BUYER", order__isnull=True), name="thread_one_general_per_buyer"
            ),
            models.UniqueConstraint(fields=["order"], condition=Q(order__isnull=False), name="thread_one_per_order"),
        ]


class ThreadParticipant(models.Model):
    thread = models.ForeignKey(Thread, on_delete=models.CASCADE, related_name="participants")
    user = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="thread_participations")
    last_delivered_id = models.BigIntegerField(default=0)
    last_read_id = models.BigIntegerField(default=0)
    is_active = models.BooleanField(default=True)
    joined_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["thread", "user"], name="thread_participant_unique")]


class Message(models.Model):
    class Kind(models.TextChoices):
        TEXT = "TEXT"
        SYSTEM = "SYSTEM"
        CALL = "CALL"

    id = models.BigAutoField(primary_key=True)
    thread = models.ForeignKey(Thread, on_delete=models.CASCADE, related_name="messages")
    sender = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    kind = models.CharField(max_length=10, choices=Kind.choices, default=Kind.TEXT)
    client_id = models.CharField(max_length=64, blank=True)
    body = models.TextField(blank=True)
    attachment = models.ForeignKey("core.StoredFile", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    order = models.ForeignKey("orders.Order", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["id"]
        indexes = [models.Index(fields=["thread", "id"])]
        constraints = [
            models.UniqueConstraint(fields=["sender", "client_id"], condition=~Q(client_id=""), name="message_client_id_unique")
        ]


class Call(models.Model):
    class Kind(models.TextChoices):
        AUDIO = "AUDIO"
        VIDEO = "VIDEO"

    class Status(models.TextChoices):
        RINGING = "RINGING", "Ringing"
        ACTIVE = "ACTIVE", "In progress"
        ENDED = "ENDED", "Ended"
        MISSED = "MISSED", "Missed"
        DECLINED = "DECLINED", "Declined"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="calls")
    thread = models.ForeignKey(Thread, null=True, blank=True, on_delete=models.PROTECT, related_name="calls")
    meeting = models.ForeignKey("crm.Meeting", null=True, blank=True, on_delete=models.PROTECT, related_name="calls")
    room = models.CharField(max_length=80, unique=True, default="")
    kind = models.CharField(max_length=5, choices=Kind.choices, default=Kind.VIDEO)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.RINGING)
    started_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_key = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    answered_at = models.DateTimeField(null=True, blank=True)
    ended_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-created_at"]
        constraints = [
            models.CheckConstraint(
                condition=Q(thread__isnull=False, meeting__isnull=True) | Q(thread__isnull=True, meeting__isnull=False),
                name="call_thread_or_meeting",
            ),
            models.UniqueConstraint(fields=["started_by", "client_key"], condition=~Q(client_key=""), name="call_client_key_unique"),
        ]

    def save(self, *args, **kwargs):
        if not self.room:
            self.room = f"ss-{uuid.uuid4().hex}"
        super().save(*args, **kwargs)

    @property
    def is_live(self) -> bool:
        return self.status in (self.Status.RINGING, self.Status.ACTIVE)


class CallParticipant(models.Model):
    class State(models.TextChoices):
        INVITED = "INVITED"
        JOINED = "JOINED"
        DECLINED = "DECLINED"
        LEFT = "LEFT"
        MISSED = "MISSED"

    call = models.ForeignKey(Call, on_delete=models.CASCADE, related_name="participants")
    user = models.ForeignKey("core.User", on_delete=models.CASCADE, related_name="call_participations")
    state = models.CharField(max_length=10, choices=State.choices, default=State.INVITED)
    invited_at = models.DateTimeField(auto_now_add=True)
    joined_at = models.DateTimeField(null=True, blank=True)
    left_at = models.DateTimeField(null=True, blank=True)
    tokens_issued = models.PositiveIntegerField(default=0)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["call", "user"], name="call_participant_unique")]

# ========================================================================
# MESSAGES & VIDEO CALL: DATABASE TABLES END
# ========================================================================
