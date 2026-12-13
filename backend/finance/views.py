# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: API: REQUESTS FROM THE APP START
# ========================================================================
from rest_framework.decorators import api_view
from rest_framework.response import Response

from core.access import Cap, require
from core.api import as_int, business_for, get_or_404, period, scoped_business_ids
from core.models import Business
from core.money import money_str
from orders.access import order_qs

from . import reports, services
from .models import CashEntry, Expense


@api_view(["GET", "POST"])
def cashbook(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.FINANCE_VIEW)
        start, end = period(request, request.user.company)
        qs = CashEntry.objects.filter(business_id__in=ids, entry_date__gte=start, entry_date__lte=end).select_related("recorded_by")
        if request.query_params.get("kind"):
            qs = qs.filter(kind__in=request.query_params["kind"].split(","))
        if request.query_params.get("financing") == "1":
            qs = qs.filter(kind__in=list(services.FINANCING))
        return Response([services.cash_payload(e) for e in qs.order_by("-entry_date", "-id")[:1000]])
    business = business_for(request.user, request.data.get("business"), Cap.FINANCE_MANAGE)
    entry, created = services.record_financing(request.user, business, request.data)
    return Response(services.cash_payload(entry), status=201 if created else 200)


@api_view(["POST"])
def cash_reverse(request, entry_id):
    entry = get_or_404(CashEntry.objects.filter(business_id__in=scoped_business_ids(request, Cap.FINANCE_VIEW)), pk=entry_id)
    require(request.user, entry.business_id, Cap.FINANCE_MANAGE)
    reversal = services.reverse_cash(request.user, entry, request.data.get("reason"))
    return Response(services.cash_payload(reversal), status=201)


@api_view(["GET", "POST"])
def expenses(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.FINANCE_VIEW)
        start, end = period(request, request.user.company)
        qs = Expense.objects.filter(business_id__in=ids, incurred_on__gte=start, incurred_on__lte=end).select_related("order", "recorded_by")
        if request.query_params.get("kind"):
            qs = qs.filter(kind=request.query_params["kind"])
        if request.query_params.get("order"):
            qs = qs.filter(order_id=as_int(request.query_params["order"], "order"))
        return Response([services.expense_payload(x) for x in qs[:1000]])
    business = business_for(request.user, request.data.get("business"), Cap.FINANCE_MANAGE)
    expense, created = services.record_expense(request.user, business, request.data)
    return Response(services.expense_payload(expense), status=201 if created else 200)


@api_view(["POST"])
def expense_reverse(request, expense_id):
    expense = get_or_404(Expense.objects.filter(business_id__in=scoped_business_ids(request, Cap.FINANCE_VIEW)), pk=expense_id)
    require(request.user, expense.business_id, Cap.FINANCE_MANAGE)
    services.reverse_expense(request.user, expense, request.data.get("reason"))
    expense.refresh_from_db()
    return Response(services.expense_payload(expense))


def _fmt(value):
    if value is None:
        return None
    if isinstance(value, (int, list)):
        return value
    return money_str(value)


@api_view(["GET"])
def summary(request):
    ids = scoped_business_ids(request, Cap.FINANCE_VIEW)
    start, end = period(request, request.user.company)
    figures = reports.finance_figures(ids, start, end)
    rows = [{"business": {"id": b.id, "name": b.name}, **{k: _fmt(v) for k, v in figures[b.id].items()}}
            for b in Business.objects.filter(id__in=ids)]
    return Response({"from": start.isoformat(), "to": end.isoformat(), "currency": request.user.company.currency, "businesses": rows})


@api_view(["GET"])
def order_profitability(request, order_id):
    order = get_or_404(order_qs(request.user).select_related("business__company"), pk=order_id)
    require(request.user, order.business_id, Cap.FINANCE_VIEW)
    return Response(reports.order_profitability(order))

# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: API: REQUESTS FROM THE APP END
# ========================================================================
