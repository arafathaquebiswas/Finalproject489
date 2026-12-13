# ========================================================================
# PRODUCTION & DISPATCH: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db.models import Q
from rest_framework.decorators import api_view
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response

from core.access import Cap, business_ids, has_cap, require
from core.api import get_or_404, iso, scoped_business_ids

from orders.access import order_qs

from . import services
from .models import Job


@api_view(["GET"])
def jobs(request):
    ids = scoped_business_ids(request, Cap.PRODUCTION_VIEW)
    qs = Job.objects.filter(business_id__in=ids).select_related("order__buyer", "assigned_to")
    status = request.query_params.get("status")
    if status:
        qs = qs.filter(status__in=status.split(","))
    if request.query_params.get("mine") in ("1", "true"):
        qs = qs.filter(Q(assigned_to=request.user))
    return Response([services.job_payload(j) for j in qs[:300]])


def _job(request, job_id, cap):
    job = get_or_404(Job.objects.filter(business_id__in=scoped_business_ids(request, Cap.PRODUCTION_VIEW)).select_related(
        "order__buyer", "business__company", "assigned_to"), pk=job_id)
    require(request.user, job.business_id, cap)
    return job


@api_view(["GET"])
def job_detail(request, job_id):
    return Response(services.job_payload(_job(request, job_id, Cap.PRODUCTION_VIEW), detail=True))


@api_view(["POST"])
def job_stage(request, job_id):
    job = _job(request, job_id, Cap.PRODUCTION_MANAGE)
    services.record_stage(request.user, job, request.data)
    job.refresh_from_db()
    return Response(services.job_payload(job, detail=True), status=201)


@api_view(["POST"])
def job_assign(request, job_id):
    job = _job(request, job_id, Cap.PRODUCTION_MANAGE)
    services.assign(request.user, job, request.data.get("user"))
    return Response(services.job_payload(job, detail=True))


def _order(request, order_id):
    """Customers reach their own orders; staff reach orders of businesses where they sell
    or run production (operations staff dispatch without seeing the sales side)."""
    from orders.models import Order

    user = request.user
    if user.is_customer:
        qs = order_qs(user)
    else:
        ids = set(business_ids(user, Cap.ORDERS_VIEW)) | set(business_ids(user, Cap.PRODUCTION_VIEW))
        qs = Order.objects.filter(business_id__in=ids)
    return get_or_404(qs.select_related("business__company"), pk=order_id)


@api_view(["GET"])
def order_delivery(request, order_id):
    order = _order(request, order_id)
    detailed = not request.user.is_customer and has_cap(request.user, order.business_id, Cap.PRODUCTION_VIEW)
    return Response(services.delivery_summary(order, detailed=detailed))


@api_view(["POST"])
def order_shipments(request, order_id):
    order = _order(request, order_id)
    require(request.user, order.business_id, Cap.PRODUCTION_MANAGE, "Only production staff record dispatches.")
    shipment, created = services.dispatch(request.user, order, request.data)
    return Response(
        {"id": shipment.id, "number": shipment.number, "dispatched_on": iso(shipment.dispatched_on), "created": created,
         "delivery": services.delivery_summary(order, detailed=True)},
        status=201 if created else 200,
    )


@api_view(["POST"])
def order_returns(request, order_id):
    order = _order(request, order_id)
    if not (has_cap(request.user, order.business_id, Cap.SALES_MANAGE) or has_cap(request.user, order.business_id, Cap.PRODUCTION_MANAGE)):
        raise PermissionDenied()
    sales_return, created = services.record_return(request.user, order, request.data)
    return Response(
        {"id": sales_return.id, "number": sales_return.number, "created": created,
         "delivery": services.delivery_summary(order, detailed=True)},
        status=201 if created else 200,
    )

# ========================================================================
# PRODUCTION & DISPATCH: API: REQUESTS FROM THE APP END
# ========================================================================
