# ========================================================================
# VIDEO CALL START
# ========================================================================
"""Audio and video calls on LiveKit.

The server decides who may be in a room: a LiveKit token is issued only to a person
invited to the call who still has access to its conversation or meeting. Tokens are
short-lived; reconnecting asks for a fresh one, which runs the same check again. Calls
that ring unanswered become missed calls through the scheduler.
"""

import datetime as dt
import logging
import time

import jwt
import requests
from django.conf import settings
from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import NotFound

from core.api import Conflict, fail, get_or_404, iso, user_brief
from core.realtime import send_to_users
from crm.access import meeting_qs
from crm.models import Meeting, MeetingParticipant
from notify.models import Category
from notify.service import publish

from . import services
from .models import Call, CallParticipant, Thread

log = logging.getLogger(__name__)
S = Call.Status
P = CallParticipant.State


def configured() -> bool:
    return bool(settings.LIVEKIT_API_KEY and settings.LIVEKIT_API_SECRET and settings.LIVEKIT_URL)


# ---------- Video call token start ----------
def livekit_token(room: str, user, ttl: int | None = None, admin: bool = False) -> str:
    """A LiveKit access token (HS256 JWT) for one identity in one room."""
    now = int(time.time())
    grant = {"room": room, "roomJoin": True, "canPublish": True, "canSubscribe": True, "canPublishData": True}
    if admin:
        grant = {"room": room, "roomAdmin": True}
    claims = {
        "iss": settings.LIVEKIT_API_KEY,
        "sub": f"user-{user.id}" if user else "server",
        "name": user.label if user else "server",
        "nbf": now - 5,
        "exp": now + (ttl or settings.CALL_TOKEN_SECONDS),
        "video": grant,
    }
    return jwt.encode(claims, settings.LIVEKIT_API_SECRET, algorithm="HS256")


def close_room(room: str) -> None:
    """Ask LiveKit to disconnect everyone still in a finished call. Best effort."""
    base = getattr(settings, "LIVEKIT_API_URL", "")
    if not base or not configured():
        return
    try:
        requests.post(
            f"{base.rstrip('/')}/twirp/livekit.RoomService/DeleteRoom",
            json={"room": room},
            headers={"Authorization": f"Bearer {livekit_token(room, None, ttl=60, admin=True)}"},
            timeout=5,
        )
    except requests.RequestException:
        log.warning("Could not close LiveKit room %s", room, exc_info=True)


# ---------------------------------------------------------------- access


def _context_access(user, call: Call) -> bool:
    if call.thread_id:
        return services.can_access(user, call.thread)
    return meeting_qs(user).filter(pk=call.meeting_id).exists()


def call_for(user, call_id) -> tuple[Call, CallParticipant]:
    call = get_or_404(Call.objects.select_related("thread__business", "meeting", "business__company", "started_by"), pk=call_id)
    participant = CallParticipant.objects.filter(call=call, user=user).first()
    if participant is None or not _context_access(user, call):
        raise NotFound()
    return call, participant


def _invitees(user, thread: Thread | None, meeting: Meeting | None) -> list[int]:
    if thread is not None:
        ids = services.recipient_ids(thread)
    else:
        ids = list(
            meeting.participants.exclude(response=MeetingParticipant.Response.DECLINED).values_list("user_id", flat=True)
        )
        if meeting.organiser_id:
            ids.append(meeting.organiser_id)
    return sorted({i for i in ids if i != user.id})


# ---------------------------------------------------------------- lifecycle


def start(user, data) -> tuple[Call, bool]:
    if not configured():
        fail("Calls are not set up on this server yet.", "detail")
    kind = str(data.get("kind") or Call.Kind.VIDEO).upper()
    if kind not in Call.Kind.values:
        fail("Choose an audio or video call.", "kind")
    client_key = str(data.get("client_key") or "")[:64]
    if client_key:
        existing = Call.objects.filter(started_by=user, client_key=client_key).first()
        if existing:
            return existing, False
    thread = meeting = None
    if data.get("thread") not in (None, ""):
        thread, _ = services.thread_for(user, data.get("thread"))
        business = thread.business
    elif data.get("meeting") not in (None, ""):
        meeting = meeting_qs(user).filter(pk=data.get("meeting")).select_related("business").first()
        if meeting is None:
            raise NotFound()
        if meeting.status != Meeting.Status.BOOKED:
            fail("Calls can only be started for a booked meeting.", "meeting")
        business = meeting.business
    else:
        fail("Start the call from a conversation or a meeting.", "thread")
    invitees = _invitees(user, thread, meeting)
    if not invitees:
        fail("There is nobody else to call in this conversation.", "detail")
    with transaction.atomic():
        # One live call per conversation or meeting: a second start joins the first.
        # Locking the conversation or meeting row serialises two people pressing call at once.
        if thread is not None:
            Thread.objects.select_for_update().filter(pk=thread.pk).first()
        else:
            Meeting.objects.select_for_update().filter(pk=meeting.pk).first()
        live = Call.objects.filter(thread=thread, meeting=meeting, status__in=[S.RINGING, S.ACTIVE]).first()
        if live is not None:
            CallParticipant.objects.get_or_create(call=live, user=user)
            return live, False
        try:
            with transaction.atomic():
                call = Call.objects.create(
                    business=business, thread=thread, meeting=meeting, kind=kind, started_by=user, client_key=client_key
                )
        except IntegrityError:
            return Call.objects.get(started_by=user, client_key=client_key), False
        CallParticipant.objects.create(call=call, user=user, state=P.JOINED, joined_at=timezone.now())
        for uid in invitees:
            CallParticipant.objects.create(call=call, user_id=uid)
        label = "video" if kind == Call.Kind.VIDEO else "audio"
        publish(
            key=f"call:{call.id}:invite",
            company=business.company,
            business=business,
            category=Category.CALLS,
            title=f"Incoming {label} call from {user.label}",
            body=thread.title if thread else meeting.title,
            target_type="call",
            target_id=call.id,
            recipients=invitees,
            data={"call": call.id, "room": call.room, "kind": kind},
        )
        send_to_users(invitees + [user.id], "call.invite", call_payload(call))
        if thread is not None:
            services.call_event(thread, f"{user.label} started a {label} call.")
    return call, True


def _broadcast(call: Call) -> None:
    ids = list(call.participants.values_list("user_id", flat=True))
    send_to_users(ids, "call.updated", call_payload(call))


def _locked(call: Call) -> Call:
    return Call.objects.select_for_update().get(pk=call.pk)


def accept(user, call: Call, participant: CallParticipant) -> Call:
    with transaction.atomic():
        call = _locked(call)
        if not call.is_live:
            raise Conflict(f"This call has already {call.get_status_display().lower()}.")
        participant.refresh_from_db()
        participant.state = P.JOINED
        participant.joined_at = participant.joined_at or timezone.now()
        participant.left_at = None
        participant.save(update_fields=["state", "joined_at", "left_at"])
        if call.status == S.RINGING:
            call.status = S.ACTIVE
            call.answered_at = timezone.now()
            call.save(update_fields=["status", "answered_at"])
        _broadcast(call)
    return call


def decline(user, call: Call, participant: CallParticipant) -> Call:
    with transaction.atomic():
        call = _locked(call)
        participant.refresh_from_db()
        if participant.state == P.INVITED:
            participant.state = P.DECLINED
            participant.save(update_fields=["state"])
        if call.status == S.RINGING and not call.participants.filter(state=P.INVITED).exists():
            _finish(call, S.DECLINED)
        _broadcast(call)
    return call


def leave(user, call: Call, participant: CallParticipant, end_for_all: bool = False) -> Call:
    with transaction.atomic():
        call = _locked(call)
        participant.refresh_from_db()
        if participant.state == P.JOINED:
            participant.state = P.LEFT
            participant.left_at = timezone.now()
            participant.save(update_fields=["state", "left_at"])
        if call.is_live:
            still_in = call.participants.filter(state=P.JOINED).count()
            if call.status == S.RINGING and (user.id == call.started_by_id or end_for_all):
                _finish(call, S.MISSED)
            elif end_for_all and user.id == call.started_by_id:
                _finish(call, S.ENDED)
            elif call.status == S.ACTIVE and still_in <= 1:
                _finish(call, S.ENDED)
        _broadcast(call)
    return call


# ---------- Join a video call start ----------
def join_token(user, call: Call, participant: CallParticipant) -> dict:
    """A fresh LiveKit token: after accepting, and again on every reconnect."""
    with transaction.atomic():
        call = _locked(call)
        participant.refresh_from_db()
        if not call.is_live:
            raise Conflict(f"This call has already {call.get_status_display().lower()}.")
        if participant.state not in (P.JOINED, P.LEFT):
            fail("Answer the call before joining it.", "detail")
        if participant.state == P.LEFT:
            participant.state = P.JOINED
            participant.left_at = None
        participant.tokens_issued += 1
        participant.save(update_fields=["state", "left_at", "tokens_issued"])
    return {
        "url": settings.LIVEKIT_URL,
        "room": call.room,
        "token": livekit_token(call.room, user),
        "identity": f"user-{user.id}",
        "expires_in": settings.CALL_TOKEN_SECONDS,
    }


def _finish(call: Call, status: str) -> None:
    call.status = status
    call.ended_at = timezone.now()
    call.save(update_fields=["status", "ended_at"])
    unanswered = list(call.participants.filter(state=P.INVITED).values_list("user_id", flat=True))
    call.participants.filter(state=P.INVITED).update(state=P.MISSED)
    call.participants.filter(state=P.JOINED).update(state=P.LEFT, left_at=call.ended_at)
    if status == S.MISSED and unanswered:
        context = call.thread.title if call.thread_id else call.meeting.title
        publish(
            key=f"call:{call.id}:missed",
            company=call.business.company,
            business=call.business,
            category=Category.CALLS,
            title=f"Missed {call.kind.lower()} call from {call.started_by.label}",
            body=context,
            target_type="call",
            target_id=call.id,
            recipients=unanswered,
        )
    if call.thread_id:
        text = {
            S.MISSED: "Missed call.",
            S.DECLINED: "Call declined.",
            S.ENDED: f"Call ended after {_duration(call)}.",
        }.get(status, "Call ended.")
        services.call_event(call.thread, text)
    room = call.room
    transaction.on_commit(lambda: close_room(room))


def _duration(call: Call) -> str:
    if not call.answered_at or not call.ended_at:
        return "0:00"
    seconds = int((call.ended_at - call.answered_at).total_seconds())
    return f"{seconds // 60}:{seconds % 60:02d}"


def expire_ringing(now=None) -> int:
    """Scheduler job: calls nobody answered within the ring time become missed calls."""
    now = now or timezone.now()
    cutoff = now - dt.timedelta(seconds=settings.CALL_RING_SECONDS)
    count = 0
    for call_id in Call.objects.filter(status=S.RINGING, created_at__lt=cutoff).values_list("id", flat=True):
        with transaction.atomic():
            call = (
                Call.objects.select_for_update(of=("self",))
                .select_related("thread", "meeting", "business__company", "started_by")
                .get(pk=call_id)
            )
            if call.status != S.RINGING:
                continue
            _finish(call, S.MISSED)
            _broadcast(call)
            count += 1
    return count


def call_payload(call: Call) -> dict:
    return {
        "id": call.id,
        "business": call.business_id,
        "thread": call.thread_id,
        "meeting": call.meeting_id,
        "kind": call.kind,
        "status": call.status,
        "started_by": user_brief(call.started_by),
        "created_at": iso(call.created_at),
        "answered_at": iso(call.answered_at),
        "ended_at": iso(call.ended_at),
        "ring_seconds": settings.CALL_RING_SECONDS,
        "participants": [
            {"user": user_brief(p.user), "state": p.state} for p in call.participants.select_related("user").order_by("id")
        ],
    }

# ========================================================================
# VIDEO CALL END
# ========================================================================
