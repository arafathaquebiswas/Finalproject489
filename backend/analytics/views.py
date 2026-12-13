# ========================================================================
# DASHBOARD & EXCEL: API: REQUESTS FROM THE APP START
# ========================================================================
from django.db import transaction
from django.http import HttpResponse
from rest_framework.decorators import api_view
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response

from core.access import Cap, business_ids, has_cap, require
from core.api import as_int, business_for, company_today, fail, get_or_404, iso, period, scoped_business_ids, user_brief
from core.audit import audit
from core.files import file_brief, save_upload
from core.models import StoredFile

from . import dashboards, excel, exports
from .access import dataset_qs
from .models import Dataset, ImportBatch

XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"


def _scope(request):
    if request.user.is_customer:
        raise PermissionDenied()
    return dashboards.Scope(request.user, request.query_params.get("business"))


def _xlsx(content: bytes, filename: str) -> HttpResponse:
    response = HttpResponse(content, content_type=XLSX)
    response["Content-Disposition"] = f'attachment; filename="{filename}"'
    response["Cache-Control"] = "no-store"
    return response


# ---------------------------------------------------------------- dashboards


@api_view(["GET"])
def dashboard_summary(request):
    scope = _scope(request)
    start, end = period(request, request.user.company)
    return Response(dashboards.summary(scope, start, end))


@api_view(["GET"])
def dashboard_monthly(request):
    scope = _scope(request)
    start, end = period(request, request.user.company)
    return Response(dashboards.monthly(scope, start, end))


@api_view(["GET"])
def dashboard_pieces(request):
    scope = _scope(request)
    start, end = period(request, request.user.company)
    return Response(dashboards.pieces(scope, start, end, request.query_params.get("by", "style")))


@api_view(["GET"])
def dashboard_outstanding(request):
    scope = _scope(request)
    _, end = period(request, request.user.company)
    return Response(dashboards.outstanding(scope, end))


@api_view(["GET"])
def dashboard_records(request):
    scope = _scope(request)
    start, end = period(request, request.user.company)
    figure = request.query_params.get("figure", "")
    return Response(dashboards.records(scope, figure, start, end, request.query_params.get("only_business")))


# ---------------------------------------------------------------- exports


def _export_scope(request):
    scope = _scope(request)
    for bid in scope.all_ids:
        require(request.user, bid, Cap.EXPORT)
    return scope


@api_view(["GET"])
def export_dashboard(request):
    scope = _export_scope(request)
    start, end = period(request, request.user.company)
    content = exports.dashboard_workbook(scope, start, end)
    audit(request.user, "export.dashboard", company=request.user.company, businesses=scope.all_ids, start=start, end=end)
    return _xlsx(content, f"dashboard-{start.isoformat()}-to-{end.isoformat()}.xlsx")


@api_view(["GET"])
def export_invoices(request):
    if request.user.is_customer:
        raise PermissionDenied()
    ids = [b for b in scoped_business_ids(request, Cap.SALES_VIEW) if has_cap(request.user, b, Cap.EXPORT)]
    if not ids:
        raise PermissionDenied("Your role does not include exports.")
    start, end = period(request, request.user.company)
    content = exports.invoices_workbook(ids, start, end, request.user.company.currency)
    return _xlsx(content, f"invoices-{start.isoformat()}-to-{end.isoformat()}.xlsx")


@api_view(["GET"])
def export_expenses(request):
    if request.user.is_customer:
        raise PermissionDenied()
    ids = [b for b in scoped_business_ids(request, Cap.FINANCE_VIEW) if has_cap(request.user, b, Cap.EXPORT)]
    if not ids:
        raise PermissionDenied("Your role does not include finance exports.")
    start, end = period(request, request.user.company)
    content = exports.expenses_workbook(ids, start, end, request.user.company.currency)
    return _xlsx(content, f"expenses-{start.isoformat()}-to-{end.isoformat()}.xlsx")


# ---------------------------------------------------------------- datasets


def dataset_payload(d: Dataset, detail=False) -> dict:
    out = {
        "id": d.id,
        "business": d.business_id,
        "name": d.name,
        "file": file_brief(d.file),
        "status": d.status,
        "sheet_names": d.sheet_names,
        "sheet_name": d.sheet_name or None,
        "header_row": d.header_row,
        "columns": d.columns,
        "row_count": d.row_count,
        "error_count": d.error_count,
        "formula_count": d.formula_count,
        "truncated": d.truncated,
        "created_by": user_brief(d.created_by),
        "created_at": iso(d.created_at),
        "purpose": "analysis",
    }
    if detail:
        out["suggested_roles"] = excel.suggest_roles(d.columns) if d.columns else {}
        out["imports"] = [excel.batch_payload(b) for b in d.imports.all()]
    return out


def _dataset(request, dataset_id) -> Dataset:
    return get_or_404(dataset_qs(request.user).select_related("file", "created_by"), pk=dataset_id)


@api_view(["GET", "POST"])
def datasets(request):
    user = request.user
    if user.is_customer:
        raise PermissionDenied()
    if request.method == "GET":
        qs = Dataset.objects.filter(business_id__in=scoped_business_ids(request, Cap.SHEETS)).select_related("file", "created_by")
        return Response([dataset_payload(d) for d in qs[:200]])
    business = business_for(user, request.data.get("business"), Cap.SHEETS)
    uploaded = request.FILES.get("file")
    if uploaded is None:
        fail("Choose an .xlsx file to upload.", "file")
    if not (uploaded.name or "").lower().endswith(".xlsx"):
        fail("Only .xlsx workbooks can be analysed. Save the file as .xlsx first.", "file")
    stored = save_upload(user, uploaded, StoredFile.Purpose.DATASET, business, request.data.get("client_ref", ""))
    existing = Dataset.objects.filter(file=stored).first()
    if existing:
        return Response(dataset_payload(existing, detail=True))
    sheets = excel.list_sheets(stored)
    with transaction.atomic():
        d = Dataset.objects.create(
            business=business,
            name=(str(request.data.get("name") or "").strip() or stored.original_name)[:200],
            file=stored,
            file_sha256=stored.sha256,
            sheet_names=[s["name"] for s in sheets],
            created_by=user,
        )
        stored.ref_type, stored.ref_id = "dataset", str(d.id)
        stored.save(update_fields=["ref_type", "ref_id"])
    out = dataset_payload(d, detail=True)
    out["sheets"] = sheets
    same = Dataset.objects.filter(business=business, file_sha256=stored.sha256).exclude(pk=d.pk).order_by("created_at")
    out["same_file_uploaded_before"] = [{"id": s.id, "name": s.name, "created_at": iso(s.created_at)} for s in same[:5]]
    return Response(out, status=201)


@api_view(["GET", "DELETE"])
def dataset_detail(request, dataset_id):
    d = _dataset(request, dataset_id)
    if request.method == "DELETE":
        if d.imports.exists():
            fail("Rows from this sheet were posted to the accounts, so it is kept as the import record.", "detail")
        if d.created_by_id != request.user.id and not has_cap(request.user, d.business_id, Cap.IMPORTS_POST):
            raise PermissionDenied()
        d.rows.all().delete()
        d.delete()
        return Response(status=204)
    return Response(dataset_payload(d, detail=True))


@api_view(["GET"])
def dataset_sheets(request, dataset_id):
    d = _dataset(request, dataset_id)
    return Response(excel.list_sheets(d.file))


@api_view(["POST"])
def dataset_sheet(request, dataset_id):
    d = _dataset(request, dataset_id)
    if d.imports.exists():
        fail("Rows from this sheet were already posted; upload the file again to analyse another sheet.", "sheet")
    header_row = as_int(request.data.get("header_row"), "header_row", required=False) or 1
    excel.parse_sheet(d, str(request.data.get("sheet") or ""), header_row)
    out = dataset_payload(d, detail=True)
    out["preview"] = _rows(d, 0, 20)
    out["errors"] = [{"row": r.row_number, "errors": r.errors} for r in d.rows.exclude(errors=[])[:100]]
    return Response(out)


def _rows(d: Dataset, offset: int, limit: int):
    return [
        {"row": r.row_number, "values": [excel.cell_value(c) if c else None for c in r.values], "errors": r.errors}
        for r in d.rows.all()[offset: offset + limit]
    ]


@api_view(["GET"])
def dataset_rows(request, dataset_id):
    d = _dataset(request, dataset_id)
    offset = as_int(request.query_params.get("offset"), "offset", required=False) or 0
    limit = min(as_int(request.query_params.get("limit"), "limit", required=False) or 100, 500)
    qs_rows = _rows(d, offset, limit)
    from core.api import jsonable

    return Response(jsonable({"columns": d.columns, "rows": qs_rows, "offset": offset, "total": d.row_count}))


@api_view(["POST"])
def dataset_chart(request, dataset_id):
    d = _dataset(request, dataset_id)
    data = request.data
    return Response(
        excel.chart(d, str(data.get("x") or ""), data.get("measure"), str(data.get("aggregation") or "sum"), str(data.get("bucket") or "month"))
    )


@api_view(["POST"])
def dataset_profit(request, dataset_id):
    d = _dataset(request, dataset_id)
    mapping = request.data.get("mapping") or {}
    if not isinstance(mapping, dict):
        fail("Map the date, sales and cost columns.", "mapping")
    return Response(excel.profit_chart(d, mapping, str(request.data.get("bucket") or "month")))


@api_view(["POST"])
def dataset_post_expenses(request, dataset_id):
    d = _dataset(request, dataset_id)
    mapping = request.data.get("mapping") or {}
    if not isinstance(mapping, dict):
        fail("Map the date and amount columns.", "mapping")
    paid = request.data.get("paid", True) not in (False, "false", "0", 0)
    batch, created = excel.post_expenses(request.user, d, mapping, paid=paid)
    out = excel.batch_payload(batch)
    out["duplicate"] = not created
    if not created:
        out["message"] = (
            f"These rows were already posted on {batch.posted_at.date().isoformat()} from '{batch.original_name}'. Nothing was posted again."
        )
    return Response(out, status=201 if created else 200)


@api_view(["GET"])
def dataset_export(request, dataset_id):
    d = _dataset(request, dataset_id)
    require(request.user, d.business_id, Cap.EXPORT)
    return _xlsx(exports.dataset_workbook(d), f"dataset-{d.id}.xlsx")


@api_view(["GET"])
def imports(request):
    if request.user.is_customer:
        raise PermissionDenied()
    ids = scoped_business_ids(request, Cap.SHEETS)
    qs = ImportBatch.objects.filter(business_id__in=ids).select_related("posted_by")
    return Response([excel.batch_payload(b) for b in qs[:200]])

# ========================================================================
# DASHBOARD & EXCEL: API: REQUESTS FROM THE APP END
# ========================================================================
