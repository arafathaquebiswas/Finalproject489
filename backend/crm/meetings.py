# ========================================================================
# MEETINGS START
# ========================================================================
"""Meeting bookings: requests, booking, conflicts, rescheduling, outcomes and reminders."""

from datetime import timedelta
from zoneinfo import ZoneInfo

from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied

from core.access import Cap, has_cap, is_staff_member
from core.api import Conflict, fail, iso, user_brief
from core.models import User
from notify.models import Category
from notify.service import publish

from .access import meeting_qs
from .models import BuyerAccount, BuyerNote, Meeting, MeetingParticipant

ACTIVE = [Meeting.Status.REQUESTED, Meeting.Status.BOOKED]


def find_conflicts(viewer, user_ids, starts, ends, exclude_id=None):
    """Meetings that overlap [starts, ends) for any of the people. Titles are shown only
    for meetings the viewer may see; others appear as 'Busy'."""
    qs = (
        Meeting.objects.filter(status__in=ACTIVE, starts_at__lt=ends, ends_at__gt=starts, participants__user_id__in=user_ids)
        .distinct()
        .prefetch_related("participants__user")
    )
    if exclude_id:
        qs = qs.exclude(pk=exclude_id)
    visible = set(meeting_qs(viewer).filter(pk__in=[m.pk for m in qs]).values_list("pk", flat=True))
    result = []
    for m in qs:
        people = [p.user.label for p in m.participants.all() if p.user_id in user_ids]
        result.append(
            {
                "meeting": m.id if m.id in visible else None,
                "title": m.title if m.id in visible else "Busy",
                "starts_at": iso(m.starts_at),
                "ends_at": iso(m.ends_at),
                "people": people,
            }
        )
    return result


def _check_times(starts, ends, tz):
    if ends <= starts:
        fail("The meeting must end after it starts.", "ends_at")
    if ends - starts > timedelta(hours=12):
        fail("A meeting can last at most 12 hours.", "ends_at")
    if starts < timezone.now() - timedelta(minutes=5):
        fail("Choose a time in the future.", "starts_at")
    try:
        ZoneInfo(tz)
    except Exception:
        fail("Unknown time zone.", "timezone")


def _raise_conflicts(conflicts):
    exc = Conflict("Someone is already booked at this time.")
    exc.detail = {"detail": "Someone is already booked at this time.", "conflicts": conflicts}
    raise exc


def payload(m: Meeting, viewer=None) -> dict:
    return {
        "id": m.id,
        "business": m.business_id,
        "buyer": {"id": m.buyer_id, "name": m.buyer.name},
        "order": {"id": m.order_id, "number": m.order.number} if m.order_id else None,
        "title": m.title,
        "agenda": m.agenda,
        "location": m.location,
        "starts_at": iso(m.starts_at),
        "ends_at": iso(m.ends_at),
        "timezone": m.timezone,
        "status": m.status,
        "status_reason": m.status_reason,
        "requested_by": user_brief(m.requested_by),
        "organiser": user_brief(m.organiser),
        "reminder_minutes": m.reminder_minutes,
        "outcome": m.outcome,
        "next_action": m.next_action,
        "next_action_date": iso(m.next_action_date),
        "participants": [
            {"user": user_brief(p.user), "response": p.response, "is_customer": p.user.is_customer}
            for p in m.participants.select_related("user")
        ],
        "version": m.version,
    }


def _notify(m: Meeting, actor, what: str, title: str, recipients=None):
    if recipients is None:
        recipients = list(m.participants.values_list("user_id", flat=True))
    publish(
        key=f"meeting:{m.id}:v{m.version}:{what}",
        company=m.business.company,
        business=m.business,
        category=Category.MEETINGS,
        title=title,
        body=f"{m.title} — {timezone.localtime(m.starts_at, ZoneInfo(m.timezone)).strftime('%d %b %Y, %H:%M')} ({m.timezone})",
        target_type="meeting",
        target_id=m.id,
        recipients=recipients,
        exclude=actor.id if actor else None,
    )


def create(user, business, account: BuyerAccount, data, order=None) -> Meeting:
    from core.api import as_datetime

    starts = as_datetime(data.get("starts_at"), "starts_at")
    ends = as_datetime(data.get("ends_at"), "ends_at")
    tz = str(data.get("timezone") or business.company.timezone)
    _check_times(starts, ends, tz)
    title = str(data.get("title", "")).strip() or "Meeting"
    reminder = int(data.get("reminder_minutes", 30) or 0)
    if reminder < 0 or reminder > 7 * 24 * 60:
        fail("Reminder must be between 0 minutes and 7 days.", "reminder_minutes")

    participant_ids = set()
    if user.is_customer:
        seller_id = data.get("seller") or account.assigned_seller_id
        if not seller_id:
            fail("Choose the seller you want to meet.", "seller")
        seller = User.objects.filter(pk=seller_id, company=user.company).first()
        if seller is None or not has_cap(seller, business.id, Cap.CRM):
            fail("This person is not a seller of this business.", "seller")
        participant_ids |= {user.id, seller.id}
        organiser, status = seller, Meeting.Status.REQUESTED
    else:
        participant_ids.add(user.id)
        for uid in data.get("participants", []) or []:
            other = User.objects.filter(pk=uid, company=user.company).first()
            if other is None or not is_staff_member(other, business.id):
                fail("Every participant must be staff of this business or the buyer.", "participants")
            participant_ids.add(other.id)
        participant_ids |= set(User.objects.filter(buyer=account.buyer, is_active=True).values_list("id", flat=True))
        organiser, status = user, Meeting.Status.BOOKED

    with transaction.atomic():
        conflicts = find_conflicts(user, participant_ids, starts, ends)
        if conflicts and not data.get("allow_conflicts"):
            _raise_conflicts(conflicts)
        m = Meeting.objects.create(
            business=business,
            buyer=account.buyer,
            order=order,
            title=title[:200],
            agenda=str(data.get("agenda", "")),
            location=str(data.get("location", ""))[:300],
            starts_at=starts,
            ends_at=ends,
            timezone=tz,
            status=status,
            requested_by=user,
            organiser=organiser,
            reminder_minutes=reminder,
        )
        for uid in participant_ids:
            response = MeetingParticipant.Response.ACCEPTED if uid == user.id else MeetingParticipant.Response.PENDING
            MeetingParticipant.objects.create(meeting=m, user_id=uid, response=response)
        if status == Meeting.Status.REQUESTED:
            _notify(m, user, "requested", f"Meeting request from {account.buyer.name}")
        else:
            _notify(m, user, "booked", "New meeting booked")
    return m


def act(user, m: Meeting, action: str, data) -> Meeting:
    from core.api import as_date, as_datetime

    staff = has_cap(user, m.business_id, Cap.CRM)
    is_participant = m.participants.filter(user=user).exists()
    with transaction.atomic():
        m = Meeting.objects.select_for_update().get(pk=m.pk)
        expected = data.get("version")
        if expected is not None and int(expected) != m.version:
            raise Conflict("This meeting was changed by someone else. Refresh to see the latest times.")
        if action == "accept":
            if not staff:
                raise PermissionDenied("Only the seller can accept a meeting request.")
            if m.status != Meeting.Status.REQUESTED:
                fail("Only a requested meeting can be accepted.")
            ids = list(m.participants.values_list("user_id", flat=True))
            conflicts = find_conflicts(user, ids, m.starts_at, m.ends_at, exclude_id=m.id)
            if conflicts and not data.get("allow_conflicts"):
                _raise_conflicts(conflicts)
            m.status = Meeting.Status.BOOKED
            MeetingParticipant.objects.update_or_create(meeting=m, user=user, defaults={"response": "ACCEPTED"})
            m.version += 1
            m.save()
            _notify(m, user, "accepted", "Meeting confirmed")
        elif action == "decline":
            if not staff:
                raise PermissionDenied("Only the seller can decline a meeting request.")
            if m.status != Meeting.Status.REQUESTED:
                fail("Only a requested meeting can be declined.")
            m.status = Meeting.Status.DECLINED
            m.status_reason = str(data.get("reason", ""))
            m.version += 1
            m.save()
            _notify(m, user, "declined", "Meeting request declined")
        elif action == "reschedule":
            if not staff:
                raise PermissionDenied("Only the seller can reschedule.")
            if m.status not in ACTIVE:
                fail("Only an open meeting can be rescheduled.")
            starts = as_datetime(data.get("starts_at"), "starts_at")
            ends = as_datetime(data.get("ends_at"), "ends_at")
            tz = str(data.get("timezone") or m.timezone)
            if (starts, ends, tz) == (m.starts_at, m.ends_at, m.timezone):
                # Saving the same time would tell everyone the meeting moved when it did not.
                fail("This is already the meeting's time. Choose a new date or start time.", "starts_at")
            _check_times(starts, ends, tz)
            ids = list(m.participants.values_list("user_id", flat=True))
            conflicts = find_conflicts(user, ids, starts, ends, exclude_id=m.id)
            if conflicts and not data.get("allow_conflicts"):
                _raise_conflicts(conflicts)
            m.starts_at, m.ends_at, m.timezone = starts, ends, tz
            m.reminder_sent_at = None
            m.version += 1
            m.save()
            _notify(m, user, "rescheduled", "Meeting moved to a new time")
        elif action == "cancel":
            if not (staff or (user.is_customer and is_participant)):
                raise PermissionDenied()
            if m.status not in ACTIVE:
                fail("This meeting is no longer open.")
            m.status = Meeting.Status.CANCELLED
            m.status_reason = str(data.get("reason", ""))
            m.version += 1
            m.save()
            _notify(m, user, "cancelled", "Meeting cancelled")
        elif action == "respond":
            # An invited person (colleague or buyer) says whether they will attend. The
            # meeting itself stays booked; the organiser decides whether to move or cancel it.
            mine = m.participants.filter(user=user).first()
            if mine is None:
                raise PermissionDenied("Only an invited person can answer the invitation.")
            if m.status != Meeting.Status.BOOKED:
                fail("You can answer only a booked meeting.")
            answer = str(data.get("response", "")).upper()
            if answer not in (MeetingParticipant.Response.ACCEPTED, MeetingParticipant.Response.DECLINED):
                fail("Answer ACCEPTED or DECLINED.", "response")
            if mine.response != answer:
                mine.response = answer
                mine.save(update_fields=["response"])
                word = "will attend" if answer == MeetingParticipant.Response.ACCEPTED else "can't attend"
                _notify(m, user, f"respond:{user.id}:{answer}", f"{user.label} {word}", recipients=[m.organiser_id])
        elif action == "complete":
            if not staff:
                raise PermissionDenied("Only the seller records the outcome.")
            if m.status != Meeting.Status.BOOKED:
                fail("Only a booked meeting can be completed.")
            outcome = str(data.get("outcome", "")).strip()
            if not outcome:
                fail("Write the decision or outcome.", "outcome")
            m.outcome = outcome
            m.next_action = str(data.get("next_action", "")).strip()
            m.next_action_date = as_date(data.get("next_action_date"), "next_action_date")
            m.status = Meeting.Status.COMPLETED
            m.version += 1
            m.save()
            text = f"Meeting “{m.title}”: {outcome}"
            if m.next_action:
                text += f"\nNext action: {m.next_action}"
            BuyerNote.objects.create(
                business=m.business,
                buyer=m.buyer,
                order=m.order,
                meeting=m,
                author=user,
                body=text,
                follow_up_date=m.next_action_date,
            )
            if m.next_action_date:
                BuyerAccount.objects.filter(business=m.business, buyer=m.buyer).update(next_follow_up=m.next_action_date)
        else:
            fail("Unknown action.")
    return m


def send_reminders(now=None) -> int:
    now = now or timezone.now()
    sent = 0
    upcoming = Meeting.objects.filter(
        status=Meeting.Status.BOOKED, reminder_sent_at__isnull=True, starts_at__gt=now, starts_at__lte=now + timedelta(days=7)
    ).select_related("business__company")
    for m in upcoming:
        if m.starts_at - timedelta(minutes=m.reminder_minutes) <= now:
            with transaction.atomic():
                locked = Meeting.objects.select_for_update().get(pk=m.pk)
                if locked.reminder_sent_at is not None:
                    continue
                _notify(locked, None, "reminder", f"Reminder: meeting in {locked.reminder_minutes} minutes")
                locked.reminder_sent_at = now
                locked.save(update_fields=["reminder_sent_at"])
                sent += 1
    return sent

# ========================================================================
# MEETINGS END
# ========================================================================
