# ========================================================================
# BUYERS & MEETINGS: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db import transaction
from django.db.models import Q
from rest_framework.decorators import api_view
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response

from core.access import Cap, has_cap
from core.api import as_date, as_datetime, as_int, business_for, fail, get_or_404, iso, scoped_business_ids, user_brief
from core.audit import audit
from core.models import Business, User
from core.views import _clean_username, temporary_password

from . import meetings
from .access import account_qs, meeting_qs
from .models import Buyer, BuyerAccount, BuyerNote, Meeting


def account_payload(a: BuyerAccount) -> dict:
    b = a.buyer
    return {
        "id": a.id,
        "business": a.business_id,
        "buyer": {
            "id": b.id,
            "name": b.name,
            "contact_name": b.contact_name,
            "email": b.email,
            "phone": b.phone,
            "address": b.address,
            "country": b.country,
        },
        "assigned_seller": user_brief(a.assigned_seller),
        "status": a.status,
        "next_follow_up": iso(a.next_follow_up),
    }


def _seller(user, business_id, seller_id):
    if seller_id in (None, ""):
        return None
    seller = User.objects.filter(pk=seller_id, company=user.company).first()
    if seller is None or not has_cap(seller, business_id, Cap.CRM):
        fail("This person is not a seller of this business.", "assigned_seller")
    return seller


@api_view(["GET", "POST"])
def buyers(request):
    user = request.user
    if user.is_customer:
        raise PermissionDenied()
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.CRM)
        qs = BuyerAccount.objects.filter(business_id__in=ids).select_related("buyer", "assigned_seller")
        if request.query_params.get("mine") in ("1", "true"):
            qs = qs.filter(assigned_seller=user)
        q = request.query_params.get("q")
        if q:
            qs = qs.filter(Q(buyer__name__icontains=q) | Q(buyer__contact_name__icontains=q) | Q(buyer__email__icontains=q))
        return Response([account_payload(a) for a in qs[:500]])
    data = request.data
    business = business_for(user, data.get("business"), Cap.CRM)
    name = str(data.get("name", "")).strip()
    if not name:
        fail("Enter the buyer's company name.", "name")
    seller = _seller(user, business.id, data.get("assigned_seller"))
    with transaction.atomic():
        buyer = Buyer.objects.create(
            company=business.company,
            name=name[:200],
            contact_name=str(data.get("contact_name", ""))[:150],
            email=str(data.get("email", ""))[:254],
            phone=str(data.get("phone", ""))[:40],
            address=str(data.get("address", "")),
            country=str(data.get("country", ""))[:80],
            created_by=user,
        )
        account = BuyerAccount.objects.create(
            business=business, buyer=buyer, assigned_seller=seller or user, status=data.get("status") or BuyerAccount.Status.ACTIVE
        )
    return Response(account_payload(account), status=201)


@api_view(["GET", "PATCH"])
def buyer_detail(request, account_id):
    user = request.user
    account = get_or_404(account_qs(user).select_related("buyer", "assigned_seller"), pk=account_id)
    if request.method == "PATCH":
        if user.is_customer or not has_cap(user, account.business_id, Cap.CRM):
            raise PermissionDenied()
        buyer = account.buyer
        for field, limit in (("name", 200), ("contact_name", 150), ("email", 254), ("phone", 40), ("country", 80), ("address", 2000)):
            if field in request.data:
                setattr(buyer, field, str(request.data[field])[:limit])
        buyer.save()
        if "assigned_seller" in request.data:
            account.assigned_seller = _seller(user, account.business_id, request.data["assigned_seller"])
        if "status" in request.data:
            if request.data["status"] not in BuyerAccount.Status.values:
                fail("Unknown status.", "status")
            account.status = request.data["status"]
        if "next_follow_up" in request.data:
            account.next_follow_up = as_date(request.data["next_follow_up"], "next_follow_up")
        account.save()
    result = account_payload(account)
    if not user.is_customer:
        from orders.models import Order

        result["notes"] = [
            {
                "id": n.id,
                "body": n.body,
                "author": user_brief(n.author),
                "order": {"id": n.order_id, "number": n.order.number} if n.order_id else None,
                "meeting": n.meeting_id,
                "follow_up_date": iso(n.follow_up_date),
                "created_at": iso(n.created_at),
            }
            for n in BuyerNote.objects.filter(buyer=account.buyer, business=account.business).select_related("author", "order")[:100]
        ]
        result["orders"] = [
            {"id": o.id, "number": o.number, "status": o.status, "created_at": iso(o.created_at)}
            for o in Order.objects.filter(buyer=account.buyer, business=account.business).order_by("-id")[:50]
        ]
        result["customer_logins"] = [user_brief(u) for u in User.objects.filter(buyer=account.buyer, is_active=True)]
    result["meetings"] = [
        meetings.payload(m) for m in Meeting.objects.filter(buyer=account.buyer, business=account.business).order_by("-starts_at")[:30]
    ]
    return Response(result)


# ---------- Buyer notes start ----------
@api_view(["POST"])
def buyer_notes(request, account_id):
    user = request.user
    account = get_or_404(account_qs(user), pk=account_id)
    if user.is_customer or not has_cap(user, account.business_id, Cap.CRM):
        raise PermissionDenied()
    body = str(request.data.get("body", "")).strip()
    if not body:
        fail("Write the note.", "body")
    order = None
    if request.data.get("order"):
        from orders.models import Order

        order = get_or_404(Order.objects.filter(business_id=account.business_id, buyer_id=account.buyer_id), pk=request.data["order"])
    follow = as_date(request.data.get("follow_up_date"), "follow_up_date")
    note = BuyerNote.objects.create(
        business_id=account.business_id, buyer_id=account.buyer_id, order=order, author=user, body=body, follow_up_date=follow
    )
    if follow:
        account.next_follow_up = follow
        account.save(update_fields=["next_follow_up"])
    return Response({"id": note.id}, status=201)


# ---------- Buyer login start ----------
@api_view(["POST"])
def buyer_customer_login(request, account_id):
    """Create a customer sign-in for this buyer. The temporary password is shown once."""
    user = request.user
    account = get_or_404(account_qs(user).select_related("buyer"), pk=account_id)
    if user.is_customer or not has_cap(user, account.business_id, Cap.CRM):
        raise PermissionDenied()
    temp = temporary_password()
    customer = User(
        username=_clean_username(request.data.get("username")),
        company=user.company,
        buyer=account.buyer,
        display_name=str(request.data.get("display_name", "")).strip()[:150],
        phone=str(request.data.get("phone", "")).strip()[:40],
        must_change_password=True,
    )
    customer.set_password(temp)
    customer.save()
    audit(user, "customer.account_created", customer, business=account.business, buyer=account.buyer.name, username=customer.username)
    return Response({"user": user_brief(customer), "temporary_password": temp}, status=201)


@api_view(["GET", "POST"])
def meeting_list(request):
    user = request.user
    if request.method == "GET":
        qs = meeting_qs(user).select_related("buyer", "order", "requested_by", "organiser")
        bid = request.query_params.get("business")
        if bid:
            qs = qs.filter(business_id=as_int(bid, "business"))
        start = request.query_params.get("from")
        if start:
            qs = qs.filter(ends_at__gte=as_datetime(start, "from"))
        status = request.query_params.get("status")
        if status:
            qs = qs.filter(status=status)
        return Response([meetings.payload(m) for m in qs.order_by("starts_at")[:300]])

    data = request.data
    if user.is_customer:
        business = get_or_404(Business.objects.filter(company=user.company, is_active=True), pk=as_int(data.get("business"), "business"))
        account, _ = BuyerAccount.objects.get_or_create(business=business, buyer=user.buyer)
    else:
        account = get_or_404(account_qs(user).select_related("business"), pk=as_int(data.get("buyer_account"), "buyer_account"))
        business = account.business
        if not has_cap(user, business.id, Cap.CRM):
            raise PermissionDenied()
    order = None
    if data.get("order"):
        from orders.models import Order

        order = get_or_404(Order.objects.filter(business=business, buyer=account.buyer), pk=data["order"])
    m = meetings.create(user, business, account, data, order=order)
    return Response(meetings.payload(m), status=201)


@api_view(["GET"])
def meeting_detail(request, meeting_id):
    m = get_or_404(meeting_qs(request.user), pk=meeting_id)
    return Response(meetings.payload(m))


@api_view(["POST"])
def meeting_action(request, meeting_id, action):
    m = get_or_404(meeting_qs(request.user), pk=meeting_id)
    m = meetings.act(request.user, m, action, request.data)
    return Response(meetings.payload(m))


@api_view(["POST"])
def meeting_conflicts(request):
    """Check availability before booking: {starts_at, ends_at, participants: [user ids], exclude}."""
    user = request.user
    starts = as_datetime(request.data.get("starts_at"), "starts_at")
    ends = as_datetime(request.data.get("ends_at"), "ends_at")
    ids = {user.id}
    for uid in request.data.get("participants", []) or []:
        other = User.objects.filter(pk=uid, company=user.company).first()
        if other is None:
            raise NotFound()
        ids.add(other.id)
    account_id = request.data.get("buyer_account")
    if account_id and not user.is_customer:
        account = get_or_404(account_qs(user), pk=account_id)
        ids |= set(User.objects.filter(buyer_id=account.buyer_id).values_list("id", flat=True))
    return Response({"conflicts": meetings.find_conflicts(user, ids, starts, ends, exclude_id=request.data.get("exclude"))})

# ========================================================================
# BUYERS & MEETINGS: API: REQUESTS FROM THE APP END
# ========================================================================
