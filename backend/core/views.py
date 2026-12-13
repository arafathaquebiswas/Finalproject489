# ========================================================================
# COMPANY, USERS & ACCESS: API: REQUESTS FROM THE APP START
# ========================================================================
import secrets
from datetime import timedelta
from zoneinfo import ZoneInfo

from django.conf import settings
from django.contrib.auth.hashers import make_password
from django.contrib.auth.password_validation import validate_password
from django.db import connection, transaction
from django.http import FileResponse
from django.utils import timezone
from rest_framework.decorators import api_view, permission_classes, throttle_classes
from rest_framework.exceptions import AuthenticationFailed, NotFound, PermissionDenied
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.throttling import AnonRateThrottle

from .access import Cap, business_ids, capability_map, invalidate, require
from .api import as_int, fail, get_or_404, iso, user_brief
from .audit import audit
from .auth import issue_token, revoke_all
from .files import can_read, file_brief, save_upload
from .models import AuditEvent, Business, Company, Membership, Role, StoredFile, User


class LoginThrottle(AnonRateThrottle):
    rate = "30/min"


def temporary_password() -> str:
    return "Tmp-" + secrets.token_urlsafe(9)


def me_payload(user: User) -> dict:
    company = user.company
    if user.is_customer:
        businesses = [
            {"id": b.id, "name": b.name, "code": b.code, "roles": ["CUSTOMER"], "capabilities": []}
            for b in Business.objects.filter(company=company, is_active=True)
        ]
    else:
        caps = capability_map(user)
        roles: dict[int, list[str]] = {}
        for m in Membership.objects.filter(user=user, is_active=True):
            roles.setdefault(m.business_id, []).append(m.role)
        businesses = [
            {
                "id": b.id,
                "name": b.name,
                "code": b.code,
                "roles": ["MAIN_BOSS"] if user.is_main_boss else sorted(roles.get(b.id, [])),
                "capabilities": sorted(caps[b.id]),
            }
            for b in Business.objects.filter(id__in=caps.keys())
        ]
    return {
        "id": user.id,
        "username": user.username,
        "name": user.label,
        "is_main_boss": user.is_main_boss,
        "is_customer": user.is_customer,
        "must_change_password": user.must_change_password,
        "company": {"id": company.id, "name": company.name, "currency": company.currency, "timezone": company.timezone}
        if company
        else None,
        "buyer": {"id": user.buyer.id, "name": user.buyer.name} if user.buyer_id else None,
        "businesses": businesses,
    }


def _clean_username(value) -> str:
    username = str(value or "").strip()
    if not username or len(username) > 150 or not all(c.isalnum() or c in "._-@" for c in username):
        fail("Use letters, numbers and . _ - @ only.", "username")
    if User.objects.filter(username__iexact=username).exists():
        fail("This username is already taken.", "username")
    return username


@api_view(["GET", "POST"])
@permission_classes([AllowAny])
@throttle_classes([LoginThrottle])
def setup(request):
    """First-run setup: creates the company and the Main Boss. Works only once."""
    if request.method == "GET":
        return Response({"needs_setup": not Company.objects.exists()})
    data = request.data
    company_name = str(data.get("company_name", "")).strip()
    if not company_name:
        fail("Enter the company name.", "company_name")
    currency = str(data.get("currency", "BDT")).strip().upper()
    if len(currency) != 3 or not currency.isalpha():
        fail("Use a three-letter currency code such as BDT.", "currency")
    tz = str(data.get("timezone", "Asia/Dhaka")).strip()
    try:
        ZoneInfo(tz)
    except Exception:
        fail("Unknown time zone.", "timezone")
    password = str(data.get("password", ""))
    with transaction.atomic():
        if connection.vendor == "postgresql":
            with connection.cursor() as cursor:
                cursor.execute("SELECT pg_advisory_xact_lock(424242)")
        if Company.objects.exists():
            raise PermissionDenied("Setup has already been completed. Sign in instead.")
        username = _clean_username(data.get("username"))
        company = Company.objects.create(name=company_name, currency=currency, timezone=tz)
        boss = User(username=username, company=company, is_main_boss=True, display_name=str(data.get("display_name", "")).strip())
        validate_password(password, boss)
        boss.set_password(password)
        boss.save()
        audit(boss, "setup.completed", company, company=company, currency=currency, timezone=tz)
    token = issue_token(boss, str(data.get("device_label", "")))
    return Response({"token": token, "me": me_payload(boss)}, status=201)


# ---------- Sign in start ----------
@api_view(["POST"])
@permission_classes([AllowAny])
@throttle_classes([LoginThrottle])
def login(request):
    username = str(request.data.get("username", "")).strip()
    password = str(request.data.get("password", ""))
    user = User.objects.filter(username__iexact=username).first()
    now = timezone.now()
    if user is not None and user.locked_until and user.locked_until > now:
        raise PermissionDenied("Too many wrong passwords. This account is locked for 15 minutes.")
    if user is None or not user.is_active or not user.check_password(password):
        if user is None:
            make_password(password)  # same work as a real check, so timing reveals nothing
        else:
            user.failed_logins += 1
            if user.failed_logins >= settings.LOGIN_MAX_FAILURES:
                user.locked_until = now + timedelta(minutes=settings.LOGIN_LOCK_MINUTES)
                user.failed_logins = 0
            user.save(update_fields=["failed_logins", "locked_until"])
        raise AuthenticationFailed("The username or password is wrong.")
    if user.failed_logins or user.locked_until:
        user.failed_logins, user.locked_until = 0, None
        user.save(update_fields=["failed_logins", "locked_until"])
    token = issue_token(user, str(request.data.get("device_label", "")))
    return Response({"token": token, "me": me_payload(user)})


DEMO_LABEL = "[DEV SEED]"
DEMO_ROLE_ORDER = {"Main Boss": 0, Role.HOLDER.label: 1, Role.SELLER.label: 2, Role.OPERATIONS.label: 3, "Customer": 4}


def _demo_role(user: User) -> tuple[str, str]:
    """A short role and scope for the sign-in screen, read from the account's real memberships."""
    if user.is_main_boss:
        return "Main Boss", "All businesses"
    if user.is_customer:
        from crm.models import BuyerAccount

        codes = sorted(BuyerAccount.objects.filter(buyer=user.buyer).values_list("business__code", flat=True))
        return "Customer", f"{user.buyer.name.replace(DEMO_LABEL, '').strip()} · buys from {', '.join(codes)}"
    labels: dict[str, list[str]] = {}
    for m in Membership.objects.filter(user=user, is_active=True).select_related("business").order_by("business__code"):
        extras = [t for flag, t in (("can_verify_safety", "verifies hazard fixes"), ("can_post_imports", "posts sheets")) if getattr(m, flag)]
        labels.setdefault(Role(m.role).label, []).append(m.business.code + (f" ({', '.join(extras)})" if extras else ""))
    if not labels:
        return "No role", "—"
    ordered = sorted(labels, key=lambda r: DEMO_ROLE_ORDER.get(r, 9))
    if len(ordered) == 1:
        return ordered[0], ", ".join(labels[ordered[0]])
    # Several roles: say which businesses go with which role.
    return " + ".join(ordered), "; ".join(f"{r} in {', '.join(labels[r])}" for r in ordered)


# ---------- Demo accounts start ----------
@api_view(["GET"])
@permission_classes([AllowAny])
def demo_accounts(request):
    """Demo sign-ins for the development seed, shown on the app's sign-in screen.

    Only answers on a development server (DJANGO_DEBUG and DEMO_LOGIN both on). Passwords come
    from the seed's own credentials file, and an account is listed only if it is a seed account
    ([DEV SEED] in both its name and its company), so real accounts can never appear.
    """
    if not (settings.DEBUG and settings.DEMO_LOGIN):
        raise NotFound()
    path = settings.DEMO_CREDENTIALS_FILE
    accounts = []
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except OSError:
        lines = []
    for line in lines:
        text = line.split("#", 1)[0].split()
        if len(text) != 2:
            continue
        username, password = text
        user = User.objects.filter(username__iexact=username, is_active=True).select_related("company").first()
        if user is None or DEMO_LABEL not in user.display_name or user.company is None or DEMO_LABEL not in user.company.name:
            continue
        role, scope = _demo_role(user)
        accounts.append({"username": user.username, "password": password, "name": user.display_name.replace(DEMO_LABEL, "").strip(), "role": role, "scope": scope})
    accounts.sort(key=lambda a: (min(DEMO_ROLE_ORDER.get(r, 9) for r in a["role"].split(" + ")), a["username"]))
    response = Response({"label": DEMO_LABEL, "accounts": accounts})
    response["Cache-Control"] = "no-store"
    return response


@api_view(["POST"])
def logout(request):
    if request.auth is not None:
        request.auth.revoked_at = timezone.now()
        request.auth.save(update_fields=["revoked_at"])
    return Response(status=204)


@api_view(["GET"])
def me(request):
    return Response(me_payload(request.user))


@api_view(["POST"])
def change_password(request):
    user = request.user
    if not user.check_password(str(request.data.get("current_password", ""))):
        fail("The current password is wrong.", "current_password")
    new = str(request.data.get("new_password", ""))
    validate_password(new, user)
    user.set_password(new)
    user.must_change_password = False
    user.save(update_fields=["password", "must_change_password"])
    revoke_all(user, except_token=request.auth)
    return Response({"ok": True})


@api_view(["GET", "POST"])
def businesses(request):
    user = request.user
    if request.method == "POST":
        if not user.is_main_boss:
            raise PermissionDenied("Only the Main Boss adds businesses.")
        name = str(request.data.get("name", "")).strip()
        code = str(request.data.get("code", "")).strip().upper()
        if not name:
            fail("Enter the business name.", "name")
        if not code or len(code) > 12 or not code.isalnum():
            fail("Use up to 12 letters or numbers.", "code")
        if Business.objects.filter(company=user.company, code=code).exists():
            fail("Another business uses this code.", "code")
        business = Business.objects.create(company=user.company, name=name, code=code)
        audit(user, "business.created", business, business=business, name=name, code=code)
        invalidate(user)
        return Response({"id": business.id, "name": business.name, "code": business.code}, status=201)
    return Response(me_payload(user)["businesses"])


def _membership_payload(m: Membership) -> dict:
    return {
        "id": m.id,
        "business": m.business_id,
        "user": user_brief(m.user),
        "phone": m.user.phone,
        "role": m.role,
        "can_verify_safety": m.can_verify_safety,
        "can_post_imports": m.can_post_imports,
        "is_active": m.is_active and m.user.is_active,
        "created_at": iso(m.created_at),
    }


def _may_manage(user, membership_role: str, business_id: int) -> None:
    require(user, business_id, Cap.STAFF_MANAGE, "Only authorised management can change staff roles.")
    if membership_role == Role.HOLDER and not user.is_main_boss:
        raise PermissionDenied("Only the Main Boss grants or changes the Business Holder role.")


# ---------- Staff & roles start ----------
@api_view(["GET", "POST"])
def staff(request):
    user = request.user
    if request.method == "GET":
        ids = business_ids(user, Cap.STAFF_MANAGE)
        bid = request.query_params.get("business")
        if bid:
            require(user, as_int(bid, "business"), Cap.STAFF_MANAGE)
            ids = [int(bid)]
        qs = Membership.objects.filter(business_id__in=ids).select_related("user").order_by("business_id", "role", "user__username")
        return Response([_membership_payload(m) for m in qs])

    data = request.data
    business_id = as_int(data.get("business"), "business")
    role = data.get("role")
    if role not in Role.values:
        fail("Choose Business Holder, Seller or Operations Staff.", "role")
    _may_manage(user, role, business_id)
    business = Business.objects.get(pk=business_id)
    temp = None
    with transaction.atomic():
        existing_id = data.get("user")
        if existing_id:
            member = get_or_404(User.objects.filter(company=user.company, buyer__isnull=True, is_main_boss=False), pk=existing_id)
        else:
            member = User(
                username=_clean_username(data.get("username")),
                company=user.company,
                display_name=str(data.get("display_name", "")).strip(),
                phone=str(data.get("phone", "")).strip()[:40],
                must_change_password=True,
            )
            temp = temporary_password()
            member.set_password(temp)
            member.save()
        membership, created = Membership.objects.get_or_create(
            user=member,
            business=business,
            role=role,
            defaults={
                "can_verify_safety": bool(data.get("can_verify_safety", False)),
                "can_post_imports": bool(data.get("can_post_imports", False)),
                "granted_by": user,
            },
        )
        if not created and not membership.is_active:
            membership.is_active = True
            membership.granted_by = user
            membership.save(update_fields=["is_active", "granted_by"])
        audit(user, "staff.role_granted", membership, business=business, member=member.username, role=role,
              can_verify_safety=membership.can_verify_safety, can_post_imports=membership.can_post_imports)
    payload = _membership_payload(membership)
    if temp:
        payload["temporary_password"] = temp  # shown once; the person must change it at first sign-in
    return Response(payload, status=201)


@api_view(["PATCH"])
def staff_detail(request, membership_id):
    user = request.user
    membership = get_or_404(Membership.objects.select_related("user", "business"), pk=membership_id, business__company=user.company)
    _may_manage(user, membership.role, membership.business_id)
    changes = {}
    for field in ("can_verify_safety", "can_post_imports", "is_active"):
        if field in request.data:
            value = bool(request.data[field])
            if getattr(membership, field) != value:
                changes[field] = value
                setattr(membership, field, value)
    if membership.user_id == user.id and changes.get("is_active") is False:
        fail("You cannot remove your own role.")
    if changes:
        membership.save()
        audit(user, "staff.role_changed", membership, business=membership.business, member=membership.user.username,
              role=membership.role, **changes)
    return Response(_membership_payload(membership))


@api_view(["POST"])
def staff_reset_password(request, membership_id):
    user = request.user
    membership = get_or_404(Membership.objects.select_related("user", "business"), pk=membership_id, business__company=user.company)
    _may_manage(user, membership.role, membership.business_id)
    member = membership.user
    temp = temporary_password()
    member.set_password(temp)
    member.must_change_password = True
    member.failed_logins, member.locked_until = 0, None
    member.save()
    revoke_all(member)
    audit(user, "staff.password_reset", member, business=membership.business, member=member.username)
    return Response({"temporary_password": temp})


@api_view(["GET"])
def people(request):
    """Colleagues in one business, for choosing chat members, job and hazard owners and
    meeting guests. Staff see the active staff of a business they belong to (optionally only
    those holding ?cap=); a customer sees only the business's sellers."""
    user = request.user
    bid = as_int(request.query_params.get("business"), "business")
    cap = str(request.query_params.get("cap") or Cap.VIEW)
    if cap not in {c.value for c in Cap}:
        fail("Unknown capability.", "cap")
    if user.is_customer:
        get_or_404(Business.objects.filter(company=user.company, is_active=True), pk=bid)
        cap = Cap.CRM
    elif bid not in capability_map(user):
        raise NotFound()
    from .access import staff_user_ids

    ids = staff_user_ids(bid, Cap(cap))
    roles: dict[int, list[str]] = {}
    for m in Membership.objects.filter(business_id=bid, user_id__in=ids, is_active=True):
        roles.setdefault(m.user_id, []).append(m.role)
    people = User.objects.filter(id__in=ids, is_active=True).order_by("display_name", "username")
    return Response(
        [
            {**user_brief(p), "roles": ["MAIN_BOSS"] if p.is_main_boss else sorted(roles.get(p.id, []))}
            for p in people
        ]
    )


# ---------- Photo upload start ----------
@api_view(["POST"])
def upload_file(request):
    user = request.user
    uploaded = request.FILES.get("file")
    if uploaded is None:
        fail("Choose a file to upload.", "file")
    purpose = str(request.data.get("purpose", "")).upper()
    business = None
    bid = request.data.get("business")
    if bid not in (None, ""):
        bid = as_int(bid, "business")
        if user.is_customer:
            business = get_or_404(Business.objects.filter(company=user.company, is_active=True), pk=bid)
        else:
            if bid not in capability_map(user):
                raise NotFound()
            business = Business.objects.get(pk=bid)
    if user.is_customer and purpose not in (StoredFile.Purpose.ORDER, StoredFile.Purpose.MESSAGE):
        raise PermissionDenied("Customers can attach order specifications and chat files only.")
    f = save_upload(user, uploaded, purpose, business=business, client_ref=str(request.data.get("client_ref", "")))
    return Response(file_brief(f), status=201)


@api_view(["GET"])
def download_file(request, file_id):
    f = StoredFile.objects.filter(pk=file_id).first()
    if f is None or not can_read(request.user, f):
        raise NotFound()
    inline = f.content_type.startswith("image/") or f.content_type == "application/pdf"
    response = FileResponse(f.file.open("rb"), content_type=f.content_type, as_attachment=not inline, filename=f.original_name)
    response["Cache-Control"] = "private, max-age=300"
    return response


@api_view(["GET"])
def audit_log(request):
    user = request.user
    ids = business_ids(user, Cap.AUDIT_VIEW)
    bid = request.query_params.get("business")
    qs = AuditEvent.objects.filter(company=user.company)
    if bid:
        require(user, as_int(bid, "business"), Cap.AUDIT_VIEW)
        qs = qs.filter(business_id=int(bid))
    elif user.is_main_boss:
        pass
    else:
        qs = qs.filter(business_id__in=ids)
    action = request.query_params.get("action")
    if action:
        qs = qs.filter(action__startswith=action)
    return Response(
        [
            {
                "id": e.id,
                "business": e.business_id,
                "actor": user_brief(e.actor),
                "action": e.action,
                "target_type": e.target_type,
                "target_id": e.target_id,
                "data": e.data,
                "created_at": iso(e.created_at),
            }
            for e in qs.select_related("actor")[:300]
        ]
    )

# ========================================================================
# COMPANY, USERS & ACCESS: API: REQUESTS FROM THE APP END
# ========================================================================
