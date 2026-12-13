# ========================================================================
# NOTIFICATIONS: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db.models import Q
from django.utils import timezone
from rest_framework.decorators import api_view
from rest_framework.response import Response

from core.api import as_int, fail

from .models import Category, Device, Notification, Preference
from .service import notification_payload


def _visible(user):
    muted = Preference.objects.filter(user=user, inbox_enabled=False).values_list("category", flat=True)
    return Notification.objects.filter(recipient=user).exclude(category__in=list(muted))


@api_view(["GET"])
def inbox(request):
    qs = _visible(request.user)
    if request.query_params.get("unread") in ("1", "true"):
        qs = qs.filter(read_at__isnull=True)
    before = as_int(request.query_params.get("before_id"), "before_id", required=False)
    if before:
        qs = qs.filter(id__lt=before)
    items = list(qs[:100])
    return Response(
        {
            "unread_count": _visible(request.user).filter(read_at__isnull=True).count(),
            "results": [notification_payload(n) for n in items],
        }
    )


@api_view(["POST"])
def mark_read(request):
    qs = Notification.objects.filter(recipient=request.user, read_at__isnull=True)
    if request.data.get("all") is True:
        updated = qs.update(read_at=timezone.now())
    else:
        ids = request.data.get("ids")
        if not isinstance(ids, list) or not ids:
            fail("Give the notification ids to mark as read.", "ids")
        updated = qs.filter(id__in=[as_int(i, "ids") for i in ids]).update(read_at=timezone.now())
    return Response({"updated": updated})


@api_view(["GET", "PUT"])
def preferences(request):
    if request.method == "PUT":
        items = request.data.get("preferences")
        if not isinstance(items, list):
            fail("Send a list of preferences.", "preferences")
        valid = set(Category.values)
        for item in items:
            category = item.get("category")
            if category not in valid:
                fail(f"Unknown category {category!r}.", "preferences")
            Preference.objects.update_or_create(
                user=request.user,
                category=category,
                defaults={
                    "inbox_enabled": bool(item.get("inbox_enabled", True)),
                    "push_enabled": bool(item.get("push_enabled", True)),
                },
            )
    stored = {p.category: p for p in Preference.objects.filter(user=request.user)}
    return Response(
        [
            {
                "category": value,
                "label": label,
                "inbox_enabled": stored[value].inbox_enabled if value in stored else True,
                "push_enabled": stored[value].push_enabled if value in stored else True,
            }
            for value, label in Category.choices
        ]
    )


@api_view(["POST", "DELETE"])
def devices(request):
    token = str(request.data.get("token", "")).strip()
    if not token or len(token) > 512:
        fail("Send the device's push token.", "token")
    if request.method == "DELETE":
        Device.objects.filter(Q(token=token) & Q(user=request.user)).delete()
        return Response(status=204)
    device, _ = Device.objects.update_or_create(token=token, defaults={"user": request.user, "last_seen_at": timezone.now()})
    return Response({"id": device.id}, status=201)

# ========================================================================
# NOTIFICATIONS: API: REQUESTS FROM THE APP END
# ========================================================================
