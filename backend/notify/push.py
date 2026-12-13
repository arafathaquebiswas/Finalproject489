# ========================================================================
# PHONE PUSH NOTIFICATIONS START
# ========================================================================
"""Android push through Firebase Cloud Messaging (HTTP v1 API).

Push is optional. Without FCM_PROJECT_ID and FCM_SERVICE_ACCOUNT_FILE the queued
deliveries are marked SKIPPED; the inbox entries are unaffected.
"""

import logging
from datetime import timedelta

import requests
from django.conf import settings
from django.utils import timezone

from .models import PushDelivery

log = logging.getLogger(__name__)
_credentials = None


def configured() -> bool:
    return bool(settings.FCM_PROJECT_ID and settings.FCM_SERVICE_ACCOUNT_FILE)


def _access_token() -> str:
    global _credentials
    from google.auth.transport.requests import Request
    from google.oauth2 import service_account

    if _credentials is None:
        _credentials = service_account.Credentials.from_service_account_file(
            settings.FCM_SERVICE_ACCOUNT_FILE, scopes=["https://www.googleapis.com/auth/firebase.messaging"]
        )
    if not _credentials.valid:
        _credentials.refresh(Request())
    return _credentials.token


def send_fcm(device_token: str, notification) -> tuple[bool, str, bool]:
    """(sent, error, permanent_failure)."""
    message = {
        "message": {
            "token": device_token,
            "notification": {"title": notification.title, "body": notification.body[:500]},
            "data": {
                "notification_id": str(notification.id),
                "category": notification.category,
                "target_type": notification.target_type,
                "target_id": notification.target_id,
            },
            "android": {"priority": "high"},
        }
    }
    response = requests.post(
        f"https://fcm.googleapis.com/v1/projects/{settings.FCM_PROJECT_ID}/messages:send",
        json=message,
        headers={"Authorization": f"Bearer {_access_token()}"},
        timeout=10,
    )
    if response.status_code == 200:
        return True, "", False
    text = response.text[:300]
    permanent = response.status_code in (400, 403, 404) or "UNREGISTERED" in text
    return False, f"HTTP {response.status_code}: {text}", permanent


def process_push(sender=None, now=None, limit: int = 200) -> dict:
    """Send due push deliveries. Each delivery is sent at most once successfully."""
    now = now or timezone.now()
    sender = sender or send_fcm
    counts = {"sent": 0, "failed": 0, "retry": 0, "skipped": 0}
    due = (
        PushDelivery.objects.filter(status=PushDelivery.Status.PENDING, next_attempt_at__lte=now)
        .select_related("device", "notification")
        .order_by("id")[:limit]
    )
    for delivery in due:
        if sender is send_fcm and not configured():
            delivery.status = PushDelivery.Status.SKIPPED
            delivery.last_error = "Push is not configured on the server; the alert is in the in-app inbox."
            delivery.save(update_fields=["status", "last_error"])
            counts["skipped"] += 1
            continue
        try:
            ok, error, permanent = sender(delivery.device.token, delivery.notification)
        except Exception as exc:  # network errors are retried
            ok, error, permanent = False, f"{type(exc).__name__}: {exc}"[:300], False
        delivery.attempts += 1
        if ok:
            delivery.status = PushDelivery.Status.SENT
            delivery.sent_at = now
            delivery.last_error = ""
            counts["sent"] += 1
        elif permanent or delivery.attempts >= settings.PUSH_MAX_ATTEMPTS:
            delivery.status = PushDelivery.Status.FAILED
            delivery.last_error = error
            counts["failed"] += 1
        else:
            delivery.next_attempt_at = now + timedelta(seconds=30 * (2 ** delivery.attempts))
            delivery.last_error = error
            counts["retry"] += 1
        delivery.save(update_fields=["status", "attempts", "next_attempt_at", "last_error", "sent_at"])
    if any(counts.values()):
        log.info("Push deliveries: %s", counts)
    return counts

# ========================================================================
# PHONE PUSH NOTIFICATIONS END
# ========================================================================
