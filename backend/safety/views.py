# ========================================================================
# SAFETY: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db.models import Q
from rest_framework.decorators import api_view
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response

from core.access import Cap, business_ids
from core.api import as_int, business_for, company_today, fail, get_or_404, scoped_business_ids

from . import services
from .access import hazard_qs, inspection_qs
from .models import Category, ChecklistVersion, Equipment, Hazard


def _staff(user):
    if user.is_customer:
        raise PermissionDenied()


@api_view(["GET"])
def checklists(request):
    _staff(request.user)
    return Response([services.checklist_payload(c) for c in ChecklistVersion.objects.filter(is_current=True)])


@api_view(["GET", "POST"])
def equipment(request):
    user = request.user
    _staff(user)
    if request.method == "GET":
        qs = Equipment.objects.filter(business_id__in=scoped_business_ids(request, Cap.VIEW)).select_related("business")
        if request.query_params.get("category") in Category.values:
            qs = qs.filter(category=request.query_params["category"])
        if request.query_params.get("active", "1") in ("1", "true"):
            qs = qs.filter(is_active=True)
        q = request.query_params.get("q")
        if q:
            qs = qs.filter(Q(code__icontains=q) | Q(name__icontains=q) | Q(location__icontains=q))
        return Response([services.equipment_payload(e) for e in qs[:500]])
    data = request.data
    business = business_for(user, data.get("business"), Cap.SAFETY_ASSIGN)
    code = str(data.get("code") or "").strip().upper()
    if not code or ":" in code:
        fail("Enter an equipment code without colons, such as FE-012.", "code")
    if data.get("category") not in Category.values:
        fail("Choose fire safety or electrical.", "category")
    if Equipment.objects.filter(business=business, code=code).exists():
        fail("This code is already used in this business.", "code")
    name = str(data.get("name") or "").strip()
    location = str(data.get("location") or "").strip()
    if not name or not location:
        fail("Enter the equipment name and where it is.", "name")
    e = Equipment.objects.create(business=business, code=code[:40], name=name[:150], category=data["category"], location=location[:200])
    return Response(services.equipment_payload(e), status=201)


@api_view(["GET", "PATCH"])
def equipment_detail(request, equipment_id):
    user = request.user
    _staff(user)
    e = get_or_404(Equipment.objects.select_related("business"), pk=equipment_id, business_id__in=business_ids(user, Cap.VIEW))
    if request.method == "PATCH":
        business_for(user, e.business_id, Cap.SAFETY_ASSIGN)
        for field, size in (("name", 150), ("location", 200)):
            if field in request.data:
                value = str(request.data[field] or "").strip()
                if not value:
                    fail("This field cannot be empty.", field)
                setattr(e, field, value[:size])
        if "is_active" in request.data:
            e.is_active = request.data["is_active"] in (True, "true", "1", 1)
        e.save()
    out = services.equipment_payload(e)
    out["recent_inspections"] = [services.inspection_payload(i) for i in inspection_qs(user).filter(equipment=e)[:20]]
    return Response(out)


@api_view(["GET"])
def equipment_lookup(request):
    _staff(request.user)
    return Response(services.equipment_payload(services.find_equipment(request.user, request.query_params.get("code"))))


@api_view(["GET", "POST"])
def inspections(request):
    user = request.user
    _staff(user)
    if request.method == "POST":
        inspection, created = services.submit_inspection(user, request.data)
        return Response(services.inspection_payload(inspection, detail=True), status=201 if created else 200)
    qs = inspection_qs(user).select_related("equipment", "checklist", "inspector")
    p = request.query_params
    if p.get("business"):
        qs = qs.filter(business_id=as_int(p["business"], "business"))
    if p.get("equipment"):
        qs = qs.filter(equipment_id=as_int(p["equipment"], "equipment"))
    if p.get("result") in ("PASS", "FAIL"):
        qs = qs.filter(result=p["result"])
    if p.get("mine") in ("1", "true"):
        qs = qs.filter(inspector=user)
    return Response([services.inspection_payload(i) for i in qs[:200]])


@api_view(["GET"])
def inspection_detail(request, inspection_id):
    _staff(request.user)
    i = get_or_404(inspection_qs(request.user).select_related("equipment", "checklist", "inspector"), pk=inspection_id)
    return Response(services.inspection_payload(i, detail=True))


@api_view(["GET", "POST"])
def hazards(request):
    user = request.user
    _staff(user)
    if request.method == "POST":
        hazard, created = services.report(user, request.data)
        return Response(services.hazard_payload(hazard, detail=True), status=201 if created else 200)
    qs = hazard_qs(user).select_related("business__company", "reported_by", "owner", "equipment")
    p = request.query_params
    if p.get("business"):
        qs = qs.filter(business_id=as_int(p["business"], "business"))
    if p.get("status"):
        statuses = [s for s in p["status"].split(",") if s in Hazard.Status.values]
        qs = qs.filter(status__in=statuses)
    elif p.get("open") in ("1", "true"):
        qs = qs.filter(status__in=Hazard.OPEN)
    if p.get("severity") in Hazard.Severity.values:
        qs = qs.filter(severity=p["severity"])
    if p.get("mine") in ("1", "true"):
        qs = qs.filter(owner=user)
    if p.get("reported_by_me") in ("1", "true"):
        qs = qs.filter(reported_by=user)
    rows = list(qs[:300])
    if p.get("overdue") in ("1", "true"):
        rows = [h for h in rows if services.hazard_payload(h)["overdue"]]
    return Response([services.hazard_payload(h) for h in rows])


@api_view(["GET"])
def hazard_detail(request, hazard_id):
    _staff(request.user)
    h = get_or_404(hazard_qs(request.user).select_related("business__company", "inspection_item__photo"), pk=hazard_id)
    return Response(services.hazard_payload(h, detail=True))


@api_view(["POST"])
def hazard_action(request, hazard_id, action):
    user = request.user
    _staff(user)
    if action == "assign":
        h = services.assign(user, hazard_id, request.data)
    elif action == "resolve":
        h = services.resolve(user, hazard_id, request.data)
    elif action == "verify":
        h = services.review(user, hazard_id, request.data, approve=True)
    else:
        h = services.review(user, hazard_id, request.data, approve=False)
    h = Hazard.objects.select_related("business__company").get(pk=h.pk)
    return Response(services.hazard_payload(h, detail=True))


@api_view(["GET"])
def attention(request):
    user = request.user
    _staff(user)
    ids = scoped_business_ids(request, Cap.SAFETY_VIEW)
    company_today_value = company_today(user.company)
    return Response(services.attention(ids, company_today_value))

# ========================================================================
# SAFETY: API: REQUESTS FROM THE APP END
# ========================================================================
