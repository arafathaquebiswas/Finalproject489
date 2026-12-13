# ========================================================================
# NOTIFICATIONS START
# ========================================================================
"""Publishing notifications.

Order of work: (1) the business event and inbox entries are written in the same
transaction as the change that caused them; (2) after commit, live WebSocket events
are sent; (3) push deliveries are queued and sent by the scheduler with retries.
A push failure never touches the inbox entry. Publishing twice with the same key
adds nothing.
"""

from django.db import IntegrityError, transaction

from core.api import iso
from core.realtime import send_to_users

from .models import Device, Notification, NotificationEvent, Preference, PushDelivery


def preferences_for(user_ids, category):
    prefs = {p.user_id: p for p in Preference.objects.filter(user_id__in=user_ids, category=category)}
    return prefs


def notification_payload(n: Notification) -> dict:
    return {
        "id": n.id,
        "category": n.category,
        "title": n.title,
        "body": n.body,
        "target_type": n.target_type,
        "target_id": n.target_id,
        "business": n.business_id,
        "created_at": iso(n.created_at),
        "read_at": iso(n.read_at),
    }


def publish(*, key, company, category, title, body, target_type, target_id, recipients, business=None, data=None, exclude=None):
    recipient_ids = sorted({int(r) for r in recipients if r and r != exclude})
    try:
        with transaction.atomic():
            event, _ = NotificationEvent.objects.get_or_create(
                key=key,
                defaults=dict(
                    company=company,
                    business=business,
                    category=category,
                    title=title[:200],
                    body=body,
                    target_type=target_type,
                    target_id=str(target_id),
                    data=data or {},
                ),
            )
    except IntegrityError:
        event = NotificationEvent.objects.get(key=key)
    existing = set(event.notifications.filter(recipient_id__in=recipient_ids).values_list("recipient_id", flat=True))
    created = []
    for uid in recipient_ids:
        if uid in existing:
            continue
        try:
            with transaction.atomic():
                created.append(
                    Notification.objects.create(
                        event=event,
                        recipient_id=uid,
                        category=event.category,
                        title=event.title,
                        body=event.body,
                        target_type=event.target_type,
                        target_id=event.target_id,
                        business=event.business,
                    )
                )
        except IntegrityError:
            continue
    if created:
        _queue_delivery(created)
    return event


def _queue_delivery(notifications):
    user_ids = [n.recipient_id for n in notifications]
    prefs = preferences_for(user_ids, notifications[0].category)
    devices: dict[int, list[Device]] = {}
    for d in Device.objects.filter(user_id__in=user_ids):
        devices.setdefault(d.user_id, []).append(d)
    for n in notifications:
        pref = prefs.get(n.recipient_id)
        if pref is None or pref.inbox_enabled:
            send_to_users([n.recipient_id], "notification", notification_payload(n))
        if pref is None or pref.push_enabled:
            for device in devices.get(n.recipient_id, []):
                PushDelivery.objects.get_or_create(notification=n, device=device)

# ========================================================================
# NOTIFICATIONS END
# ========================================================================
