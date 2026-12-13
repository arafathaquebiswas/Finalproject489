# ========================================================================
# INVOICES & PAYMENTS: API: REQUESTS FROM THE APP START
# ========================================================================
from rest_framework.decorators import api_view
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response

from core.access import Cap, require
from core.api import as_int, business_for, get_or_404, period, scoped_business_ids
from core.models import Business
from core.money import money_str
from orders.access import order_qs

from . import services
from .models import CustomerPayment, Invoice


def _invoice_qs(request):
    user = request.user
    if user.is_customer:
        return Invoice.objects.filter(buyer_id=user.buyer_id, business__company=user.company)
    return Invoice.objects.filter(business_id__in=scoped_business_ids(request, Cap.SALES_VIEW))


@api_view(["GET"])
def invoices(request):
    qs = _invoice_qs(request).select_related("business__company", "order", "buyer")
    p = request.query_params
    if p.get("business"):
        qs = qs.filter(business_id=as_int(p["business"], "business"))
    if p.get("buyer"):
        qs = qs.filter(buyer_id=as_int(p["buyer"], "buyer"))
    if p.get("order"):
        qs = qs.filter(order_id=as_int(p["order"], "order"))
    rows = [services.invoice_payload(i) for i in qs.order_by("-issue_date", "-id")[:500]]
    if p.get("open") == "1":
        rows = [r for r in rows if r["status"] != "PAID"]
    return Response(rows)


@api_view(["GET"])
def invoice_detail(request, invoice_id):
    inv = get_or_404(_invoice_qs(request).select_related("business__company", "order", "buyer"), pk=invoice_id)
    return Response(services.invoice_payload(inv, detail=True))


@api_view(["POST"])
def order_invoices(request, order_id):
    order = get_or_404(order_qs(request.user).select_related("business"), pk=order_id)
    require(request.user, order.business_id, Cap.SALES_MANAGE, "Only sales staff issue invoices.")
    inv, created = services.issue_invoice(request.user, order, request.data)
    inv = Invoice.objects.select_related("business__company", "order", "buyer").get(pk=inv.pk)
    return Response(services.invoice_payload(inv, detail=True), status=201 if created else 200)


@api_view(["POST"])
def credit_notes(request, invoice_id):
    inv = get_or_404(_invoice_qs(request), pk=invoice_id)
    require(request.user, inv.business_id, Cap.SALES_MANAGE, "Only sales staff issue credit notes.")
    note, created = services.issue_credit_note(request.user, inv, request.data)
    inv = Invoice.objects.select_related("business__company", "order", "buyer").get(pk=inv.pk)
    return Response(services.invoice_payload(inv, detail=True), status=201 if created else 200)


@api_view(["GET", "POST"])
def payments(request):
    user = request.user
    if request.method == "GET":
        if user.is_customer:
            qs = CustomerPayment.objects.filter(buyer_id=user.buyer_id, business__company=user.company)
        else:
            qs = CustomerPayment.objects.filter(business_id__in=scoped_business_ids(request, Cap.SALES_VIEW))
        if request.query_params.get("buyer"):
            qs = qs.filter(buyer_id=as_int(request.query_params["buyer"], "buyer"))
        qs = qs.select_related("buyer", "order", "recorded_by").order_by("-received_on", "-id")[:500]
        return Response([services.payment_payload(p) for p in qs])
    if user.is_customer:
        raise PermissionDenied("Payments are recorded by the seller when they are received.")
    business = business_for(user, request.data.get("business"), Cap.SALES_MANAGE)
    payment, created = services.record_payment(user, business, request.data)
    return Response(services.payment_payload(payment), status=201 if created else 200)


@api_view(["GET"])
def statement(request):
    from crm.models import Buyer

    user = request.user
    bid = as_int(request.query_params.get("business"), "business")
    if user.is_customer:
        business = get_or_404(Business.objects.filter(company=user.company), pk=bid)
        buyer = user.buyer
    else:
        business = business_for(user, bid, Cap.SALES_VIEW)
        buyer = get_or_404(Buyer.objects.filter(accounts__business=business), pk=as_int(request.query_params.get("buyer"), "buyer"))
    return Response(services.statement(business, buyer))


@api_view(["GET"])
def summary(request):
    ids = scoped_business_ids(request, Cap.SALES_VIEW)
    start, end = period(request, request.user.company)
    figures = services.sales_figures(ids, start, end)
    rows = []
    for b in Business.objects.filter(id__in=ids):
        f = figures[b.id]
        rows.append({"business": {"id": b.id, "name": b.name}, **{k: (money_str(v) if not isinstance(v, int) else v) for k, v in f.items()}})
    return Response({"from": start.isoformat(), "to": end.isoformat(), "currency": request.user.company.currency, "businesses": rows})

# ========================================================================
# INVOICES & PAYMENTS: API: REQUESTS FROM THE APP END
# ========================================================================
