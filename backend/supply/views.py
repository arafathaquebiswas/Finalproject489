# ========================================================================
# STOCK & PURCHASING: API: REQUESTS FROM THE APP START
# ========================================================================
from rest_framework.decorators import api_view
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response

from core.access import Cap, has_cap
from core.api import as_int, business_for, fail, get_or_404, iso, scoped_business_ids, user_brief
from core.money import qty_str

from . import services
from .models import GoodsReceipt, Item, Location, MaterialIssue, StockMovement, Supplier, SupplierBill, SupplierPayment, Unit


def _supplier_payload(s):
    return {"id": s.id, "business": s.business_id, "name": s.name, "contact_name": s.contact_name, "phone": s.phone,
            "email": s.email, "address": s.address}


@api_view(["GET", "POST"])
def suppliers(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.PURCHASING)
        return Response([_supplier_payload(s) for s in Supplier.objects.filter(business_id__in=ids)])
    business = business_for(request.user, request.data.get("business"), Cap.PURCHASING)
    name = str(request.data.get("name", "")).strip()
    if not name:
        fail("Enter the supplier name.", "name")
    if Supplier.objects.filter(business=business, name__iexact=name).exists():
        fail("This supplier already exists.", "name")
    s = Supplier.objects.create(
        business=business, name=name[:200], contact_name=str(request.data.get("contact_name", ""))[:150],
        phone=str(request.data.get("phone", ""))[:40], email=str(request.data.get("email", ""))[:254],
        address=str(request.data.get("address", "")),
    )
    return Response(_supplier_payload(s), status=201)


def _stock_or_purchasing(user, business_id):
    if not (has_cap(user, business_id, Cap.STOCK) or has_cap(user, business_id, Cap.PURCHASING)):
        raise PermissionDenied()


@api_view(["GET", "POST"])
def items(request):
    user = request.user
    if request.method == "GET":
        ids = sorted(set(scoped_business_ids(request, Cap.STOCK)) | set(scoped_business_ids(request, Cap.PURCHASING)))
        qs = Item.objects.filter(business_id__in=ids)
        if request.query_params.get("kind"):
            qs = qs.filter(kind=request.query_params["kind"])
        return Response([services.item_payload(i) for i in qs])
    business = business_for(user, request.data.get("business"), Cap.VIEW)
    _stock_or_purchasing(user, business.id)
    data = request.data
    sku = str(data.get("sku", "")).strip()
    name = str(data.get("name", "")).strip()
    if not sku or not name:
        fail("Enter the item code and name.", "sku")
    if data.get("kind") not in Item.Kind.values:
        fail("Choose fabric, trim, packaging or finished garments.", "kind")
    if data.get("unit") not in Unit.values:
        fail("Choose metres, kilograms or pieces.", "unit")
    if Item.objects.filter(business=business, sku__iexact=sku).exists():
        fail("This item code already exists.", "sku")
    item = Item.objects.create(business=business, sku=sku[:60], name=name[:200], kind=data["kind"], unit=data["unit"])
    return Response(services.item_payload(item), status=201)


@api_view(["GET", "POST"])
def locations(request):
    user = request.user
    if request.method == "GET":
        ids = sorted(set(scoped_business_ids(request, Cap.STOCK)) | set(scoped_business_ids(request, Cap.PURCHASING)))
        return Response([{"id": l.id, "business": l.business_id, "name": l.name} for l in Location.objects.filter(business_id__in=ids)])
    business = business_for(user, request.data.get("business"), Cap.VIEW)
    _stock_or_purchasing(user, business.id)
    name = str(request.data.get("name", "")).strip()
    if not name:
        fail("Enter the location name.", "name")
    loc, _ = Location.objects.get_or_create(business=business, name=name[:120])
    return Response({"id": loc.id, "business": loc.business_id, "name": loc.name}, status=201)


@api_view(["GET", "POST"])
def bills(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.PURCHASING)
        qs = SupplierBill.objects.filter(business_id__in=ids).select_related("supplier", "business__company")
        if request.query_params.get("supplier"):
            qs = qs.filter(supplier_id=as_int(request.query_params["supplier"], "supplier"))
        result = [services.bill_payload(b) for b in qs[:500]]
        if request.query_params.get("open") == "1":
            result = [b for b in result if b["status"] != "PAID"]
        return Response(result)
    business = business_for(request.user, request.data.get("business"), Cap.PURCHASING)
    bill, created = services.create_bill(request.user, business, request.data)
    return Response(services.bill_payload(bill, lines=True), status=201 if created else 200)


@api_view(["GET"])
def bill_detail(request, bill_id):
    ids = scoped_business_ids(request, Cap.PURCHASING)
    bill = get_or_404(SupplierBill.objects.filter(business_id__in=ids).select_related("supplier", "business__company"), pk=bill_id)
    return Response(services.bill_payload(bill, lines=True))


def _receipt_payload(r):
    return {
        "id": r.id, "business": r.business_id, "supplier": r.supplier.name if r.supplier_id else None, "bill": r.bill_id,
        "location": r.location.name, "received_on": iso(r.received_on), "received_by": user_brief(r.received_by),
        "lines": [{"item": l.item.name, "quantity": qty_str(l.quantity), "unit": l.unit, "unit_cost": str(l.unit_cost)}
                  for l in r.lines.select_related("item")],
    }


@api_view(["GET", "POST"])
def receipts(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.STOCK)
        qs = GoodsReceipt.objects.filter(business_id__in=ids).select_related("supplier", "location", "received_by")[:200]
        return Response([_receipt_payload(r) for r in qs])
    business = business_for(request.user, request.data.get("business"), Cap.STOCK)
    receipt, created = services.receive(request.user, business, request.data)
    return Response(_receipt_payload(receipt), status=201 if created else 200)


def _issue_payload(i):
    return {
        "id": i.id, "business": i.business_id, "job": {"id": i.job_id, "number": i.job.number, "order": i.job.order.number},
        "location": i.location.name, "issued_on": iso(i.issued_on), "issued_by": user_brief(i.issued_by),
        "lines": [{"item": l.item.name, "quantity": qty_str(l.quantity), "unit": l.unit, "unit_cost": str(l.unit_cost),
                   "amount": str(l.amount)} for l in i.lines.select_related("item")],
    }


@api_view(["GET", "POST"])
def issues(request):
    from production.models import Job

    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.STOCK)
        qs = MaterialIssue.objects.filter(business_id__in=ids).select_related("job__order", "location", "issued_by")[:200]
        return Response([_issue_payload(i) for i in qs])
    business = business_for(request.user, request.data.get("business"), Cap.STOCK)
    job = get_or_404(Job.objects.filter(business=business), pk=as_int(request.data.get("job"), "job"))
    issue, created = services.issue_to_job(request.user, business, job, request.data)
    return Response(_issue_payload(issue), status=201 if created else 200)


@api_view(["GET", "POST"])
def supplier_payments(request):
    if request.method == "GET":
        ids = scoped_business_ids(request, Cap.PURCHASING)
        qs = SupplierPayment.objects.filter(business_id__in=ids).select_related("supplier", "recorded_by")[:300]
        return Response([services.payment_payload(p) for p in qs])
    business = business_for(request.user, request.data.get("business"), Cap.PURCHASING)
    payment, created = services.pay_supplier(request.user, business, request.data)
    return Response(services.payment_payload(payment), status=201 if created else 200)


@api_view(["GET"])
def stock(request):
    ids = sorted(set(scoped_business_ids(request, Cap.STOCK)) | set(scoped_business_ids(request, Cap.PURCHASING)))
    location = request.query_params.get("location")
    return Response(services.stock_balances(ids, as_int(location, "location", required=False), request.query_params.get("kind")))


@api_view(["GET"])
def movements(request):
    ids = sorted(set(scoped_business_ids(request, Cap.STOCK)) | set(scoped_business_ids(request, Cap.PURCHASING)))
    qs = StockMovement.objects.filter(business_id__in=ids).select_related("item", "location", "created_by")
    if request.query_params.get("item"):
        qs = qs.filter(item_id=as_int(request.query_params["item"], "item"))
    if request.query_params.get("location"):
        qs = qs.filter(location_id=as_int(request.query_params["location"], "location"))
    return Response([services.movement_payload(m) for m in qs[:500]])

# ========================================================================
# STOCK & PURCHASING: API: REQUESTS FROM THE APP END
# ========================================================================
