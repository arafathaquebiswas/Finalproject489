# ========================================================================
# MESSAGES & VIDEO CALL: API: REQUESTS FROM THE APP START
# ========================================================================
from rest_framework.decorators import api_view
from rest_framework.response import Response

from core.api import as_int, fail

from . import calls, services
from .models import Call, CallParticipant, Message, Thread

PAGE = 50


@api_view(["GET", "POST"])
def threads(request):
    user = request.user
    if request.method == "GET":
        qs = services.visible_threads(user)
        p = request.query_params
        if p.get("business"):
            qs = qs.filter(business_id=as_int(p.get("business"), "business"))
        if p.get("kind") in Thread.Kind.values:
            qs = qs.filter(kind=p.get("kind"))
        if p.get("buyer"):
            qs = qs.filter(buyer_id=as_int(p.get("buyer"), "buyer"))
        if p.get("order"):
            qs = qs.filter(order_id=as_int(p.get("order"), "order"))
        if p.get("mine") in ("1", "true"):
            qs = qs.filter(participants__user=user, participants__is_active=True)
        rows = list(services.thread_list(user, qs)[:200])
        return Response(
            {"results": [services.thread_payload(t, user) for t in rows], "unread_total": sum(services._unread(t, user) for t in rows)}
        )
    data = request.data
    kind = str(data.get("kind") or Thread.Kind.BUYER)
    if kind == Thread.Kind.INTERNAL:
        if user.is_customer:
            fail("Customers can message the business from a buyer conversation.", "kind")
        thread = services.create_internal_thread(user, data.get("business"), data.get("members") or [], data.get("title"))
        return Response(services.thread_payload(thread, user, detail=True), status=201)
    thread, created = services.open_buyer_thread(
        user, data.get("business"), data.get("buyer"), data.get("order"), str(data.get("title") or "")
    )
    return Response(services.thread_payload(thread, user, detail=True), status=201 if created else 200)


@api_view(["GET"])
def thread_detail(request, thread_id):
    thread, _ = services.thread_for(request.user, thread_id)
    return Response(services.thread_payload(thread, request.user, detail=True))


@api_view(["POST"])
def order_thread(request, order_id):
    thread, created = services.open_buyer_thread(request.user, None, order_id=order_id)
    return Response(services.thread_payload(thread, request.user, detail=True), status=201 if created else 200)


@api_view(["GET", "POST"])
def messages(request, thread_id):
    user = request.user
    thread, participant = services.thread_for(user, thread_id)
    if request.method == "POST":
        message, created = services.send(user, thread, participant, request.data)
        delivered, read = services.receipt_floor(thread, user.id)
        return Response(
            services.message_payload(message, user, {"delivered": delivered, "read": read}), status=201 if created else 200
        )
    p = request.query_params
    limit = min(as_int(p.get("limit"), "limit", required=False) or PAGE, 200)
    qs = Message.objects.filter(thread=thread).select_related("sender", "attachment", "order")
    if p.get("after"):
        rows = list(qs.filter(id__gt=as_int(p.get("after"), "after")).order_by("id")[:limit])
    else:
        if p.get("before"):
            qs = qs.filter(id__lt=as_int(p.get("before"), "before"))
        rows = list(qs.order_by("-id")[:limit])[::-1]
    delivered, read = services.receipt_floor(thread, user.id)
    floors = {"delivered": delivered, "read": read}
    return Response(
        {
            "thread": thread.id,
            "results": [services.message_payload(m, user, floors) for m in rows],
            "read_up_to": participant.last_read_id,
            "has_more": len(rows) == limit,
        }
    )


@api_view(["POST"])
def receipts(request, thread_id):
    """{"up_to": <message id>, "read": true|false}"""
    user = request.user
    thread, participant = services.thread_for(user, thread_id)
    read = request.data.get("read", True) not in (False, "false", "0", 0)
    return Response(services.mark(user, thread, participant, request.data.get("up_to"), read))


@api_view(["POST"])
def members(request, thread_id):
    user = request.user
    thread, _ = services.thread_for(user, thread_id)
    services.add_members(user, thread, request.data.get("members") or [])
    return Response(services.thread_payload(thread, user, detail=True))


@api_view(["POST"])
def leave_thread(request, thread_id):
    user = request.user
    thread, participant = services.thread_for(user, thread_id)
    services.leave(user, thread, participant)
    return Response(status=204)


# ---------------------------------------------------------------- calls


def _with_token(user, call: Call) -> dict:
    out = calls.call_payload(call)
    call, participant = calls.call_for(user, call.id)
    if call.is_live and participant.state == CallParticipant.State.JOINED:
        out["connection"] = calls.join_token(user, call, participant)
    return out


@api_view(["GET", "POST"])
def call_list(request):
    user = request.user
    if request.method == "GET":
        qs = Call.objects.filter(participants__user=user).select_related("started_by").order_by("-created_at")
        if request.query_params.get("live") in ("1", "true"):
            qs = qs.filter(status__in=[Call.Status.RINGING, Call.Status.ACTIVE])
        out = []
        for call in qs[:50]:
            if calls._context_access(user, call):
                out.append(calls.call_payload(call))
        return Response(out)
    call, created = calls.start(user, request.data)
    call, participant = calls.call_for(user, call.id)
    if call.is_live and participant.state != CallParticipant.State.JOINED:
        call = calls.accept(user, call, participant)
    return Response(_with_token(user, call), status=201 if created else 200)


@api_view(["GET"])
def call_detail(request, call_id):
    call, _ = calls.call_for(request.user, call_id)
    return Response(calls.call_payload(call))


@api_view(["POST"])
def call_action(request, call_id, action):
    user = request.user
    call, participant = calls.call_for(user, call_id)
    if action == "accept":
        call = calls.accept(user, call, participant)
        return Response(_with_token(user, call))
    if action == "decline":
        return Response(calls.call_payload(calls.decline(user, call, participant)))
    if action == "leave":
        end_for_all = request.data.get("end_for_all") in (True, "true", "1", 1)
        return Response(calls.call_payload(calls.leave(user, call, participant, end_for_all)))
    if action == "token":
        return Response(calls.join_token(user, call, participant))
    fail("Unknown call action.", "action")

# ========================================================================
# MESSAGES & VIDEO CALL: API: REQUESTS FROM THE APP END
# ========================================================================
