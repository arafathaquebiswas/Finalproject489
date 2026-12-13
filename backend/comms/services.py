# ========================================================================
# MESSAGES & VIDEO CALL: BUSINESS RULES START
# ========================================================================
"""Who may see a conversation, and sending, delivery and read receipts.

Access is decided from the user's current rights each time, not from the participant
row alone, so a person whose role is removed loses the thread, its files and its calls.
- Buyer thread: the buyer's customer accounts, and staff with CRM rights in the business.
- Internal thread: staff of the business with internal-chat rights who were added to it.
"""

from django.db import IntegrityError, transaction
from django.db.models import Count, F, OuterRef, Q, Subquery, Value
from django.db.models.functions import Coalesce
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied

from core.access import Cap, business_ids, capability_map, has_cap, staff_user_ids
from core.api import as_int, fail, get_or_404, iso, user_brief
from core.files import attach, file_brief
from core.models import Business, StoredFile, User
from core.realtime import send_to_users
from crm.models import Buyer, BuyerAccount
from notify.models import Category
from notify.service import publish
from orders.access import order_qs

from .models import Message, Thread, ThreadParticipant

MAX_BODY = 4000
TK = Thread.Kind


# ---------------------------------------------------------------- access


def can_access(user, thread: Thread, participant: ThreadParticipant | None = None) -> bool:
    if not user.is_authenticated or not user.is_active:
        return False
    if thread.business.company_id != user.company_id:
        return False
    if user.is_customer:
        return thread.kind == TK.BUYER and thread.buyer_id == user.buyer_id
    caps = capability_map(user).get(thread.business_id)
    if not caps:
        return False
    if thread.kind == TK.BUYER:
        return Cap.CRM in caps
    if participant is None:
        participant = ThreadParticipant.objects.filter(thread=thread, user=user).first()
    return Cap.CHAT_INTERNAL in caps and participant is not None and participant.is_active


def can_view_thread(user, thread_id: int) -> bool:
    thread = Thread.objects.select_related("business").filter(pk=thread_id).first()
    return thread is not None and can_access(user, thread)


def thread_for(user, thread_id) -> tuple[Thread, ThreadParticipant]:
    """The thread and the user's participant row. Someone entitled to a buyer thread who
    has not opened it before (a holder, a new customer login) is added on first open."""
    thread = get_or_404(Thread.objects.select_related("business", "buyer", "order"), pk=thread_id)
    participant = ThreadParticipant.objects.filter(thread=thread, user=user).first()
    if not can_access(user, thread, participant):
        raise NotFound()
    if participant is None:
        participant, _ = ThreadParticipant.objects.get_or_create(thread=thread, user=user)
    elif not participant.is_active:
        participant.is_active = True
        participant.save(update_fields=["is_active"])
    return thread, participant


def visible_threads(user):
    if user.is_customer:
        return Thread.objects.filter(kind=TK.BUYER, buyer_id=user.buyer_id, business__company_id=user.company_id)
    crm = business_ids(user, Cap.CRM)
    internal = business_ids(user, Cap.CHAT_INTERNAL)
    return Thread.objects.filter(
        Q(kind=TK.BUYER, business_id__in=crm)
        | Q(kind=TK.INTERNAL, business_id__in=internal, participants__user=user, participants__is_active=True)
    ).distinct()


def recipient_ids(thread: Thread) -> list[int]:
    """Everyone who should hear about a new message: active participants who still have access."""
    out = []
    for p in thread.participants.filter(is_active=True).select_related("user"):
        if can_access(p.user, thread, p):
            out.append(p.user_id)
    return out


# ---------------------------------------------------------------- threads


def _sales_staff(business_id: int, buyer_id: int) -> list[int]:
    account = BuyerAccount.objects.filter(business_id=business_id, buyer_id=buyer_id).select_related("assigned_seller").first()
    if account and account.assigned_seller_id and has_cap(account.assigned_seller, business_id, Cap.CRM):
        return [account.assigned_seller_id]
    business = Business.objects.get(pk=business_id)
    boss = set(User.objects.filter(company_id=business.company_id, is_main_boss=True).values_list("id", flat=True))
    return [uid for uid in staff_user_ids(business_id, Cap.CRM) if uid not in boss]


def _add(thread: Thread, user_ids) -> None:
    for uid in set(user_ids):
        ThreadParticipant.objects.get_or_create(thread=thread, user_id=uid)


def open_buyer_thread(user, business_id, buyer_id=None, order_id=None, title="") -> tuple[Thread, bool]:
    """The buyer's general thread with a business, or the thread for one order. Created on first use."""
    order = None
    if order_id not in (None, ""):
        order = order_qs(user).filter(pk=as_int(order_id, "order")).select_related("business").first()
        if order is None:
            raise NotFound()
        business_id, buyer_id = order.business_id, order.buyer_id
    business = Business.objects.filter(pk=as_int(business_id, "business"), company_id=user.company_id, is_active=True).first()
    if business is None:
        raise NotFound()
    if user.is_customer:
        buyer_id = user.buyer_id
    else:
        if not has_cap(user, business.id, Cap.CRM):
            raise NotFound() if business.id not in capability_map(user) else PermissionDenied()
        buyer_id = as_int(buyer_id, "buyer")
        if not BuyerAccount.objects.filter(business=business, buyer_id=buyer_id).exists():
            fail("This buyer is not a customer of this business.", "buyer")
    buyer = get_or_404(Buyer.objects, pk=buyer_id, company_id=user.company_id)
    lookup = dict(business=business, kind=TK.BUYER, buyer=buyer, order=order)
    existing = Thread.objects.filter(**lookup).first()
    if existing:
        thread, created = existing, False
    else:
        try:
            with transaction.atomic():
                default_title = f"Order {order.number}" if order else f"{buyer.name} — {business.name}"
                thread = Thread.objects.create(**lookup, title=(title or default_title)[:200], created_by=user)
                created = True
        except IntegrityError:
            thread, created = Thread.objects.get(**lookup), False
    customers = User.objects.filter(buyer_id=buyer.id, is_active=True).values_list("id", flat=True)
    _add(thread, [user.id, *customers, *_sales_staff(business.id, buyer.id)])
    return thread, created


def create_internal_thread(user, business_id, member_ids, title) -> Thread:
    business = Business.objects.filter(pk=as_int(business_id, "business"), company_id=user.company_id).first()
    if business is None or business.id not in capability_map(user):
        raise NotFound()
    if not has_cap(user, business.id, Cap.CHAT_INTERNAL):
        raise PermissionDenied("Your role does not allow internal chat in this business.")
    title = str(title or "").strip()
    if not title:
        fail("Give the conversation a name.", "title")
    members = _staff_members(business.id, member_ids)
    with transaction.atomic():
        thread = Thread.objects.create(business=business, kind=TK.INTERNAL, title=title[:200], created_by=user)
        _add(thread, [user.id, *members])
    return thread


def _staff_members(business_id: int, member_ids) -> list[int]:
    if not isinstance(member_ids, list):
        fail("Choose who to add.", "members")
    allowed = set(staff_user_ids(business_id, Cap.CHAT_INTERNAL))
    ids = {as_int(m, "members") for m in member_ids}
    if ids - allowed:
        fail("Only staff of this business can be added to an internal conversation.", "members")
    return sorted(ids)


def add_members(user, thread: Thread, member_ids) -> None:
    if thread.kind != TK.INTERNAL:
        fail("People are added to buyer conversations through the buyer's account.", "members")
    members = _staff_members(thread.business_id, member_ids)
    for uid in members:
        p, created = ThreadParticipant.objects.get_or_create(thread=thread, user_id=uid)
        if not created and not p.is_active:
            p.is_active = True
            p.save(update_fields=["is_active"])
    _system(thread, f"{user.label} added {', '.join(User.objects.get(pk=u).label for u in members)}.")


def leave(user, thread: Thread, participant: ThreadParticipant) -> None:
    if thread.kind != TK.INTERNAL:
        fail("You cannot leave a buyer conversation.", "detail")
    participant.is_active = False
    participant.save(update_fields=["is_active"])
    _system(thread, f"{user.label} left the conversation.")


# ---------------------------------------------------------------- messages


def _system(thread: Thread, text: str, kind=Message.Kind.SYSTEM) -> Message:
    m = Message.objects.create(thread=thread, sender=None, kind=kind, body=text)
    Thread.objects.filter(pk=thread.pk).update(last_message_at=m.created_at)
    send_to_users(recipient_ids(thread), "message.new", message_payload(m, None, {}))
    return m


def call_event(thread: Thread, text: str) -> None:
    _system(thread, text, kind=Message.Kind.CALL)


def send(user, thread: Thread, participant: ThreadParticipant, data) -> tuple[Message, bool]:
    client_id = str(data.get("client_id") or "")[:64]
    if client_id:
        existing = Message.objects.filter(sender=user, client_id=client_id).first()
        if existing:
            if existing.thread_id != thread.id:
                fail("This message id was already used in another conversation.", "client_id")
            return existing, False
    body = str(data.get("body") or "").strip()
    if len(body) > MAX_BODY:
        fail(f"Messages can be at most {MAX_BODY} characters.", "body")
    attachment_id = data.get("attachment")
    if not body and not attachment_id:
        fail("Type a message or attach a file.", "body")
    order = None
    if data.get("order") not in (None, ""):
        order = order_qs(user).filter(pk=as_int(data.get("order"), "order"), business_id=thread.business_id).first()
        if order is None or (thread.buyer_id and order.buyer_id != thread.buyer_id):
            fail("This order does not belong to this conversation.", "order")
    elif thread.order_id:
        order = thread.order
    try:
        with transaction.atomic():
            message = Message.objects.create(
                thread=thread, sender=user, client_id=client_id, body=body, order=order
            )
            if attachment_id:
                message.attachment = attach(
                    attachment_id, user, "thread", thread.id, business=thread.business, purposes=[StoredFile.Purpose.MESSAGE]
                )
                message.save(update_fields=["attachment"])
            Thread.objects.filter(pk=thread.pk).update(last_message_at=message.created_at)
            ThreadParticipant.objects.filter(pk=participant.pk).update(last_read_id=message.id, last_delivered_id=message.id)
            recipients = recipient_ids(thread)
            preview = body[:140] if body else f"Sent a file: {message.attachment.original_name}"
            publish(
                key=f"message:{message.id}",
                company=thread.business.company,
                business=thread.business,
                category=Category.MESSAGES,
                title=f"{user.label}: {thread.title}"[:200],
                body=preview,
                target_type="thread",
                target_id=thread.id,
                recipients=recipients,
                exclude=user.id,
                data={"message": message.id},
            )
            send_to_users(recipients, "message.new", message_payload(message, None, {}))
    except IntegrityError:
        if not client_id:
            raise
        return Message.objects.get(sender=user, client_id=client_id), False
    return message, True


def mark(user, thread: Thread, participant: ThreadParticipant, up_to, read: bool) -> dict:
    """Move the user's delivered (and, if `read`, read) marker forward. Never backwards."""
    up_to = as_int(up_to, "up_to")
    latest = thread.messages.order_by("-id").values_list("id", flat=True).first() or 0
    up_to = min(up_to, latest)
    fields = {"last_delivered_id": up_to}
    if read:
        fields["last_read_id"] = up_to
    changed = False
    for field, value in fields.items():
        if value > getattr(participant, field):
            setattr(participant, field, value)
            changed = True
    if changed:
        participant.save(update_fields=list(fields))
        if read:
            from notify.models import Notification

            Notification.objects.filter(
                recipient=user, target_type="thread", target_id=str(thread.id), read_at__isnull=True
            ).update(read_at=timezone.now())
        send_to_users(
            recipient_ids(thread),
            "thread.receipts",
            {"thread": thread.id, "user": user.id, "delivered_up_to": participant.last_delivered_id, "read_up_to": participant.last_read_id},
        )
    return {"delivered_up_to": participant.last_delivered_id, "read_up_to": participant.last_read_id}


def receipt_floor(thread: Thread, exclude_user_id: int) -> tuple[int, int]:
    """Lowest delivered and read markers among the other active participants."""
    others = [
        (p.last_delivered_id, p.last_read_id)
        for p in thread.participants.filter(is_active=True).exclude(user_id=exclude_user_id).select_related("user")
        if can_access(p.user, thread, p)
    ]
    if not others:
        return 0, 0
    return min(o[0] for o in others), min(o[1] for o in others)


def message_payload(m: Message, viewer, floors) -> dict:
    status = None
    if viewer is not None and m.sender_id == viewer.id:
        delivered, read = floors.get("delivered", 0), floors.get("read", 0)
        status = "read" if m.id <= read else "delivered" if m.id <= delivered else "sent"
    return {
        "id": m.id,
        "thread": m.thread_id,
        "kind": m.kind,
        "client_id": m.client_id or None,
        "sender": user_brief(m.sender),
        "body": m.body,
        "attachment": file_brief(m.attachment),
        "order": {"id": m.order_id, "number": m.order.number} if m.order_id else None,
        "created_at": iso(m.created_at),
        "status": status,
    }


def thread_list(user, qs):
    unread = (
        Message.objects.filter(thread=OuterRef("pk"), id__gt=OuterRef("_last_read"))
        .exclude(sender=user)
        .order_by()
        .values("thread")
        .annotate(n=Count("id"))
        .values("n")
    )
    mine = ThreadParticipant.objects.filter(thread=OuterRef("pk"), user=user)
    return (
        qs.select_related("business", "buyer", "order")
        .annotate(
            _last_read=Subquery(mine.values("last_read_id")[:1]),
            _joined=Subquery(mine.values("is_active")[:1]),
        )
        .annotate(unread=Coalesce(Subquery(unread), Value(0)))
        .order_by(F("last_message_at").desc(nulls_last=True), "-id")
    )


def _unread(t: Thread, viewer) -> int:
    if getattr(t, "_last_read", None) is not None:
        return int(getattr(t, "unread", 0) or 0)
    p = ThreadParticipant.objects.filter(thread=t, user=viewer).first()
    if p is not None:
        return t.messages.filter(id__gt=p.last_read_id).exclude(sender=viewer).count()
    # Not opened yet: everything is new to the buyer's own login; for other staff it is
    # someone else's conversation, so it does not count as unread.
    return t.messages.exclude(sender=viewer).count() if viewer.is_customer else 0


def thread_payload(t: Thread, viewer, detail=False) -> dict:
    last = t.messages.order_by("-id").select_related("sender").first()
    out = {
        "id": t.id,
        "business": {"id": t.business_id, "name": t.business.name},
        "kind": t.kind,
        "title": t.title,
        "buyer": {"id": t.buyer_id, "name": t.buyer.name} if t.buyer_id else None,
        "order": {"id": t.order_id, "number": t.order.number} if t.order_id else None,
        "last_message_at": iso(t.last_message_at),
        "last_message": (
            {"id": last.id, "sender": user_brief(last.sender), "body": last.body[:140], "has_attachment": last.attachment_id is not None}
            if last
            else None
        ),
        "unread": _unread(t, viewer),
        "joined": bool(getattr(t, "_joined", False)),
    }
    if detail:
        out["participants"] = [
            {"user": user_brief(p.user), "is_customer": p.user.is_customer, "active": p.is_active}
            for p in t.participants.select_related("user").order_by("joined_at")
        ]
    return out

# ========================================================================
# MESSAGES & VIDEO CALL: BUSINESS RULES END
# ========================================================================
