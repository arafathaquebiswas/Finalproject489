# ========================================================================
# COMPANY, USERS & ACCESS: WHO MAY SEE WHAT START
# ========================================================================
"""Role-based access: which capabilities a user holds in which business.

This is the single place that maps roles to permissions. Every API view checks
capabilities through these functions, so the rules are enforced on the server for
records, downloads, exports, chat and calls alike.
"""

from enum import StrEnum

from rest_framework.exceptions import NotFound, PermissionDenied

from .models import Business, Membership, Role


class Cap(StrEnum):
    VIEW = "view"
    STAFF_MANAGE = "staff.manage"
    CATALOG_MANAGE = "catalog.manage"
    CRM = "crm"
    ORDERS_VIEW = "orders.view"
    ORDERS_DECIDE = "orders.decide"
    PURCHASING = "purchasing"
    STOCK = "stock"
    PRODUCTION_VIEW = "production.view"
    PRODUCTION_MANAGE = "production.manage"
    SALES_VIEW = "sales.view"
    SALES_MANAGE = "sales.manage"
    FINANCE_VIEW = "finance.view"
    FINANCE_MANAGE = "finance.manage"
    DASHBOARD_SALES = "dashboard.sales"
    DASHBOARD_FINANCE = "dashboard.finance"
    SHEETS = "sheets"
    IMPORTS_POST = "imports.post"
    EXPORT = "export"
    CHAT_INTERNAL = "chat.internal"
    SAFETY_VIEW = "safety.view"
    SAFETY_INSPECT = "safety.inspect"
    SAFETY_REPORT = "safety.report"
    SAFETY_ASSIGN = "safety.assign"
    SAFETY_VERIFY = "safety.verify"
    AUDIT_VIEW = "audit.view"


ALL_CAPS = frozenset(Cap)

ROLE_CAPS: dict[str, frozenset[Cap]] = {
    # A holder controls the business, its staff and finances, and can act as a seller.
    Role.HOLDER: ALL_CAPS,
    Role.SELLER: frozenset(
        {
            Cap.VIEW, Cap.CATALOG_MANAGE, Cap.CRM, Cap.ORDERS_VIEW, Cap.ORDERS_DECIDE,
            Cap.PRODUCTION_VIEW, Cap.SALES_VIEW, Cap.SALES_MANAGE, Cap.DASHBOARD_SALES,
            Cap.SHEETS, Cap.EXPORT, Cap.CHAT_INTERNAL, Cap.SAFETY_REPORT,
        }
    ),
    Role.OPERATIONS: frozenset(
        {
            Cap.VIEW, Cap.STOCK, Cap.PRODUCTION_VIEW, Cap.PRODUCTION_MANAGE, Cap.CHAT_INTERNAL,
            Cap.SAFETY_VIEW, Cap.SAFETY_INSPECT, Cap.SAFETY_REPORT,
        }
    ),
}

# Extra permissions granted to selected staff.
FLAG_CAPS: dict[str, frozenset[Cap]] = {
    "can_verify_safety": frozenset({Cap.SAFETY_VIEW, Cap.SAFETY_VERIFY}),
    "can_post_imports": frozenset({Cap.SHEETS, Cap.IMPORTS_POST}),
}


def capability_map(user) -> dict[int, frozenset[Cap]]:
    """{business_id: capabilities} for a signed-in staff member. Empty for customers."""
    cached = getattr(user, "_cap_map", None)
    if cached is not None:
        return cached
    result: dict[int, frozenset[Cap]] = {}
    if getattr(user, "is_authenticated", False) and user.is_active and user.company_id and not user.is_customer:
        if user.is_main_boss:
            ids = Business.objects.filter(company_id=user.company_id, is_active=True).values_list("id", flat=True)
            result = {bid: ALL_CAPS for bid in ids}
        else:
            memberships = Membership.objects.filter(
                user=user, is_active=True, business__is_active=True, business__company_id=user.company_id
            )
            merged: dict[int, set[Cap]] = {}
            for m in memberships:
                caps = merged.setdefault(m.business_id, set())
                caps |= ROLE_CAPS[m.role]
                for flag, extra in FLAG_CAPS.items():
                    if getattr(m, flag):
                        caps |= extra
            result = {bid: frozenset(caps) for bid, caps in merged.items()}
    user._cap_map = result
    return result


def invalidate(user) -> None:
    if hasattr(user, "_cap_map"):
        del user._cap_map


def has_cap(user, business_id, cap: Cap) -> bool:
    return cap in capability_map(user).get(int(business_id), frozenset())


def business_ids(user, cap: Cap) -> list[int]:
    return [bid for bid, caps in capability_map(user).items() if cap in caps]


def is_staff_member(user, business_id=None) -> bool:
    caps = capability_map(user)
    return bool(caps) if business_id is None else int(business_id) in caps


def require(user, business_id, cap: Cap, message: str | None = None) -> None:
    caps = capability_map(user).get(int(business_id))
    if caps is None:
        raise NotFound()
    if cap not in caps:
        raise PermissionDenied(message or "Your role does not allow this in this business.")


def roles_in(user, business_id) -> list[str]:
    if user.is_main_boss:
        return ["MAIN_BOSS"]
    return list(
        Membership.objects.filter(user=user, business_id=business_id, is_active=True).values_list("role", flat=True)
    )


def staff_user_ids(business_id, cap: Cap) -> list[int]:
    """Users holding `cap` in a business (including the Main Boss)."""
    from .models import User

    business = Business.objects.get(pk=business_id)
    ids = set(User.objects.filter(company_id=business.company_id, is_main_boss=True, is_active=True).values_list("id", flat=True))
    for m in Membership.objects.filter(business_id=business_id, is_active=True, user__is_active=True):
        caps = set(ROLE_CAPS[m.role])
        for flag, extra in FLAG_CAPS.items():
            if getattr(m, flag):
                caps |= extra
        if cap in caps:
            ids.add(m.user_id)
    return sorted(ids)

# ========================================================================
# COMPANY, USERS & ACCESS: WHO MAY SEE WHAT END
# ========================================================================
