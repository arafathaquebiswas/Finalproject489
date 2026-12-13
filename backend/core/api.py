# ========================================================================
# COMPANY, USERS & ACCESS: API START
# ========================================================================
"""Shared API helpers: errors, parameter parsing, business scoping, JSON formatting."""

import datetime as dt
from decimal import Decimal
from zoneinfo import ZoneInfo

from django.core.exceptions import ObjectDoesNotExist
from django.core.exceptions import PermissionDenied as DjangoPermissionDenied
from django.core.exceptions import ValidationError as DjangoValidationError
from django.utils import timezone
from rest_framework.exceptions import APIException, NotFound, PermissionDenied, ValidationError
from rest_framework.views import exception_handler as drf_exception_handler

from .access import Cap, business_ids, capability_map, require
from .models import Business


class Conflict(APIException):
    status_code = 409
    default_detail = "Someone else changed this record first. Refresh and try again."
    default_code = "conflict"


def exception_handler(exc, context):
    if isinstance(exc, DjangoValidationError):
        if hasattr(exc, "error_dict"):
            exc = ValidationError(exc.message_dict)
        else:
            exc = ValidationError({"detail": exc.messages})
    elif isinstance(exc, DjangoPermissionDenied):
        exc = PermissionDenied(str(exc) or None)
    elif isinstance(exc, ObjectDoesNotExist):
        exc = NotFound()
    return drf_exception_handler(exc, context)


def fail(message: str, field: str = "detail"):
    raise ValidationError({field: [message]})


def get_or_404(queryset, **lookup):
    try:
        return queryset.get(**lookup)
    except (ObjectDoesNotExist, ValueError, TypeError):
        raise NotFound()


def as_int(value, name: str, required: bool = True):
    if value in (None, ""):
        if required:
            fail("This field is required.", name)
        return None
    try:
        return int(value)
    except (TypeError, ValueError):
        fail("Must be a whole number.", name)


def as_date(value, name: str, required: bool = False):
    if value in (None, ""):
        if required:
            fail("This field is required.", name)
        return None
    if isinstance(value, dt.date):
        return value
    try:
        return dt.date.fromisoformat(str(value)[:10])
    except ValueError:
        fail("Use the date format YYYY-MM-DD.", name)


def as_datetime(value, name: str, required: bool = True):
    if value in (None, ""):
        if required:
            fail("This field is required.", name)
        return None
    try:
        parsed = dt.datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        fail("Use an ISO 8601 date and time.", name)
    if timezone.is_naive(parsed):
        fail("Include a time zone offset.", name)
    return parsed


def business_for(user, business_id, cap: Cap) -> Business:
    """The business a request acts on, after checking the capability."""
    bid = as_int(business_id, "business")
    require(user, bid, cap)
    return Business.objects.select_related("company").get(pk=bid)


def scoped_business_ids(request, cap: Cap) -> list[int]:
    """Business ids for a list request: ?business=<id> narrows to one, otherwise all permitted."""
    allowed = business_ids(request.user, cap)
    requested = request.query_params.get("business")
    if requested not in (None, ""):
        bid = as_int(requested, "business")
        if bid not in capability_map(request.user):
            raise NotFound()
        if bid not in allowed:
            raise PermissionDenied("Your role does not allow this in this business.")
        return [bid]
    return allowed


def company_zone(company) -> ZoneInfo:
    try:
        return ZoneInfo(company.timezone)
    except Exception:
        return ZoneInfo("Asia/Dhaka")


def company_today(company) -> dt.date:
    return timezone.now().astimezone(company_zone(company)).date()


def period(request, company):
    """(from_date, to_date) from ?from=&to=, defaulting to the current year to date."""
    today = company_today(company)
    start = as_date(request.query_params.get("from"), "from") or dt.date(today.year, 1, 1)
    end = as_date(request.query_params.get("to"), "to") or today
    if end < start:
        fail("The end date is before the start date.", "to")
    return start, end


def iso(value):
    if value is None:
        return None
    if isinstance(value, dt.datetime):
        return value.astimezone(dt.timezone.utc).isoformat().replace("+00:00", "Z")
    return value.isoformat()


def jsonable(value):
    if isinstance(value, Decimal):
        return str(value)
    if isinstance(value, (dt.date, dt.datetime)):
        return iso(value)
    if isinstance(value, dict):
        return {str(k): jsonable(v) for k, v in value.items()}
    if isinstance(value, (list, tuple, set)):
        return [jsonable(v) for v in value]
    return value


def user_brief(user):
    if user is None:
        return None
    return {"id": user.id, "username": user.username, "name": user.label}

# ========================================================================
# COMPANY, USERS & ACCESS: API END
# ========================================================================
