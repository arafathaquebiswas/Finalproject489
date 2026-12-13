# ========================================================================
# CATALOGUE & ORDERS: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db.models import Prefetch
from rest_framework.decorators import api_view
from rest_framework.exceptions import NotFound, PermissionDenied
from rest_framework.response import Response

from core.access import Cap, capability_map, has_cap
from core.api import as_int, business_for, fail, get_or_404
from core.files import attach
from core.models import Business, StoredFile
from core.money import money

from . import services
from .access import order_qs
from .models import Garment, Order, OrderRevision


def _catalog_business_ids(user):
    if user.is_customer:
        return list(Business.objects.filter(company=user.company, is_active=True).values_list("id", flat=True))
    return list(capability_map(user).keys())


def _str_list(value, name):
    if value is None:
        return []
    if not isinstance(value, list) or len(value) > 40 or not all(isinstance(v, str) and 0 < len(v.strip()) <= 60 for v in value):
        fail("Give a list of up to 40 short names.", name)
    return [v.strip() for v in value]


@api_view(["GET", "POST"])
def catalog(request):
    user = request.user
    if request.method == "GET":
        ids = _catalog_business_ids(user)
        bid = request.query_params.get("business")
        if bid:
            bid = as_int(bid, "business")
            if bid not in ids:
                raise NotFound()
            ids = [bid]
        qs = Garment.objects.filter(business_id__in=ids).select_related("image")
        if user.is_customer or request.query_params.get("active") == "1":
            qs = qs.filter(is_active=True)
        q = request.query_params.get("q")
        if q:
            qs = qs.filter(name__icontains=q) | qs.filter(style_code__icontains=q)
        return Response([services.garment_payload(g) for g in qs[:500]])

    data = request.data
    business = business_for(user, data.get("business"), Cap.CATALOG_MANAGE)
    style = str(data.get("style_code", "")).strip()
    name = str(data.get("name", "")).strip()
    if not style or len(style) > 40:
        fail("Enter a style code.", "style_code")
    if not name:
        fail("Enter the garment name.", "name")
    if Garment.objects.filter(business=business, style_code__iexact=style).exists():
        fail("This style code already exists.", "style_code")
    try:
        price = money(data.get("base_price", "0"))
    except ValueError:
        fail("Enter a price.", "base_price")
    g = Garment.objects.create(
        business=business,
        style_code=style,
        name=name[:200],
        description=str(data.get("description", "")),
        category=str(data.get("category", ""))[:80],
        sizes=_str_list(data.get("sizes"), "sizes"),
        colours=_str_list(data.get("colours"), "colours"),
        base_price=price,
    )
    if data.get("image"):
        g.image = attach(data["image"], user, "garment", g.id, business=business, purposes=[StoredFile.Purpose.CATALOG])
        g.save(update_fields=["image"])
    return Response(services.garment_payload(g), status=201)


@api_view(["GET", "PATCH"])
def catalog_detail(request, garment_id):
    user = request.user
    g = get_or_404(Garment.objects.filter(business_id__in=_catalog_business_ids(user)), pk=garment_id)
    if request.method == "PATCH":
        if not has_cap(user, g.business_id, Cap.CATALOG_MANAGE):
            raise PermissionDenied()
        data = request.data
        for field, limit in (("name", 200), ("description", 5000), ("category", 80)):
            if field in data:
                setattr(g, field, str(data[field])[:limit])
        if "sizes" in data:
            g.sizes = _str_list(data["sizes"], "sizes")
        if "colours" in data:
            g.colours = _str_list(data["colours"], "colours")
        if "base_price" in data:
            g.base_price = money(data["base_price"])
        if "is_active" in data:
            g.is_active = bool(data["is_active"])
        if data.get("image"):
            g.image = attach(data["image"], user, "garment", g.id, business=g.business, purposes=[StoredFile.Purpose.CATALOG])
        g.save()
    return Response(services.garment_payload(g))


def _with_related(qs):
    return qs.select_related("business__company", "buyer", "created_by").prefetch_related(
        Prefetch("revisions", queryset=OrderRevision.objects.select_related("proposed_by", "decided_by", "buyer_agreed_by", "sample_file"))
    )


@api_view(["GET", "POST"])
def orders(request):
    user = request.user
    if request.method == "GET":
        qs = order_qs(user)
        params = request.query_params
        if params.get("business"):
            qs = qs.filter(business_id=as_int(params["business"], "business"))
        if params.get("status"):
            qs = qs.filter(status__in=params["status"].split(","))
        if params.get("buyer"):
            qs = qs.filter(buyer_id=as_int(params["buyer"], "buyer"))
        if params.get("awaiting") == "seller":
            qs = qs.filter(status=Order.Status.PENDING)
        if params.get("q"):
            qs = qs.filter(number__icontains=params["q"]) | qs.filter(buyer__name__icontains=params["q"])
        return Response([services.order_payload(o, user) for o in _with_related(qs)[:300]])
    business = get_or_404(Business.objects.filter(company=user.company, is_active=True), pk=as_int(request.data.get("business"), "business"))
    order, created = services.create_order(user, business, request.data)
    order = _with_related(Order.objects.filter(pk=order.pk)).get()
    return Response(services.order_payload(order, user, detail=True), status=201 if created else 200)


@api_view(["GET"])
def order_detail(request, order_id):
    order = get_or_404(_with_related(order_qs(request.user)), pk=order_id)
    return Response(services.order_payload(order, request.user, detail=True))


ACTIONS = {"decide": services.decide, "propose": services.propose, "respond": services.respond, "cancel": services.cancel}


@api_view(["POST"])
def order_action(request, order_id, action):
    if action not in ACTIONS:
        raise NotFound()
    get_or_404(order_qs(request.user), pk=order_id)  # hides orders the user may not see
    ACTIONS[action](request.user, order_id, request.data)
    order = _with_related(Order.objects.filter(pk=order_id)).get()
    return Response(services.order_payload(order, request.user, detail=True))

# ========================================================================
# CATALOGUE & ORDERS: API: REQUESTS FROM THE APP END
# ========================================================================
