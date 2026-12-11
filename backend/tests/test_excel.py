"""Acceptance: Excel upload, charts, posting, re-import detection and export."""

import datetime as dt
import io
from decimal import Decimal

from django.core.files.uploadedfile import SimpleUploadedFile
from django.db.models import Sum
from openpyxl import Workbook, load_workbook

from finance.models import Expense

from .helpers import api

XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"


def workbook(rows, sheet="Data", extra_sheet=False, formula_cells=(), text_cells=()):
    wb = Workbook()
    ws = wb.active
    ws.title = sheet
    for r in rows:
        ws.append(r)
    for ref, formula in formula_cells:
        ws[ref] = formula
    for ref, text in text_cells:
        ws[ref] = text
        ws[ref].data_type = "s"
    if extra_sheet:
        wb.create_sheet("Notes").append(["Prepared by accounts"])
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


def upload(client, business, content, name):
    r = client.post("/api/v1/datasets/", {"business": business.id, "file": SimpleUploadedFile(name, content, content_type=XLSX)}, format="multipart")
    assert r.status_code in (200, 201), r.content
    return r.json()


def choose(client, ds, sheet="Data"):
    r = client.post(f"/api/v1/datasets/{ds['id']}/sheet/", {"sheet": sheet, "header_row": 1}, format="json")
    assert r.status_code == 200, r.content
    return r.json()


def col(ds, name):
    return next(c["key"] for c in ds["columns"] if c["name"] == name)


SALES_ROWS = [
    ["Date", "Style", "Pieces", "Sales"],
    [dt.datetime(2026, 1, 5), "POLO-01", 100, 45000],
    [dt.datetime(2026, 1, 20), "TEE-02", 50, 11000.5],
    [dt.datetime(2026, 2, 3), "POLO-01", 200, 90000],
    [dt.datetime(2026, 2, 14), "POLO-01", 10, 4500],
    [dt.datetime(2026, 2, 28), "TEE-02", 5, 1100.25],
]

EXPENSE_ROWS = [
    ["Date", "Category", "Description", "Amount"],
    [dt.datetime(2026, 1, 3), "Rent", "January rent", 20000],
    [dt.datetime(2026, 1, 15), "Utilities", "Electricity", 3500.75],
    [dt.datetime(2026, 2, 3), "Rent", "February rent", 20000],
    [dt.datetime(2026, 2, 9), "Transport", "Courier", "1,250.50"],
]


def test_sheet_choice_types_and_chart_totals(world):
    w = world
    seller = api(w.seller_a1)
    ds = upload(seller, w.a, workbook(SALES_ROWS, extra_sheet=True), "sales.xlsx")
    assert ds["sheet_names"] == ["Data", "Notes"]
    assert ds["purpose"] == "analysis"
    ds = choose(seller, ds)
    types = {c["name"]: c["type"] for c in ds["columns"]}
    assert types == {"Date": "date", "Style": "text", "Pieces": "number", "Sales": "number"}
    assert ds["row_count"] == 5 and ds["error_count"] == 0

    r = seller.post(f"/api/v1/datasets/{ds['id']}/chart/", {"x": col(ds, "Date"), "measure": col(ds, "Sales"), "aggregation": "sum", "bucket": "month"}, format="json")
    assert r.status_code == 200, r.content
    chart = r.json()
    assert [(p["label"], p["value"]) for p in chart["points"]] == [("2026-01", "56000.5"), ("2026-02", "95600.25")]
    assert chart["total"] == "151600.75"
    assert chart["source"] == "analysis"

    r = seller.post(f"/api/v1/datasets/{ds['id']}/chart/", {"x": col(ds, "Style"), "measure": col(ds, "Pieces"), "aggregation": "sum"}, format="json")
    assert {p["label"]: p["value"] for p in r.json()["points"]} == {"POLO-01": "310", "TEE-02": "55"}
    r = seller.post(f"/api/v1/datasets/{ds['id']}/chart/", {"x": col(ds, "Style"), "aggregation": "count"}, format="json")
    assert {p["label"]: p["value"] for p in r.json()["points"]} == {"POLO-01": "3", "TEE-02": "2"}

    # Analysis data never touches the official accounts.
    assert Expense.objects.count() == 0
    f = api(w.holder_a).get(f"/api/v1/finance/summary/?business={w.a.id}").json()["businesses"][0]
    assert f["net_sales"] == "0.00"


def test_sales_only_sheet_gives_sales_graph_and_names_missing_costs(world):
    w = world
    seller = api(w.seller_a1)
    ds = choose(seller, upload(seller, w.a, workbook(SALES_ROWS), "sales.xlsx"))
    r = seller.post(f"/api/v1/datasets/{ds['id']}/profit/", {"mapping": {"date": col(ds, "Date"), "sales": col(ds, "Sales")}}, format="json")
    assert r.status_code == 200, r.content
    p = r.json()
    assert p["profit_available"] is False
    assert p["missing"] == ["Cost of goods sold", "Operating expenses"]
    assert "cost of goods sold" in p["message"]
    assert [(x["label"], x["sales"], x["gross_profit"]) for x in p["points"]] == [("2026-01", "56000.50", None), ("2026-02", "95600.25", None)]


def test_posting_needs_permission_and_renamed_copy_changes_nothing(world):
    w = world
    content = workbook(EXPENSE_ROWS)
    seller = api(w.seller_a1)
    ds = choose(seller, upload(seller, w.a, content, "expenses.xlsx"))
    mapping = {"date": col(ds, "Date"), "amount": col(ds, "Amount"), "category": col(ds, "Category"), "description": col(ds, "Description")}
    # Sellers may analyse sheets but not post them to the accounts.
    r = seller.post(f"/api/v1/datasets/{ds['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.status_code == 403
    assert Expense.objects.count() == 0

    holder = api(w.holder_a)
    r = holder.post(f"/api/v1/datasets/{ds['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.status_code == 201, r.content
    batch = r.json()
    assert batch["rows_posted"] == 4 and batch["rows_rejected"] == 0
    assert batch["total_posted"] == "44751.25"
    count = Expense.objects.filter(business=w.a).count()
    total = Expense.objects.filter(business=w.a).aggregate(t=Sum("amount"))["t"]
    assert (count, total) == (4, Decimal("44751.25"))

    # Same bytes under another name: recognised on upload and refused on posting.
    copy = upload(holder, w.a, content, "expenses (copy) final.xlsx")
    assert copy["same_file_uploaded_before"][0]["id"] == ds["id"]
    copy = choose(holder, copy)
    r = holder.post(f"/api/v1/datasets/{copy['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.status_code == 200, r.content
    assert r.json()["duplicate"] is True and r.json()["id"] == batch["id"]
    # Re-saved file (different bytes, same rows) is also recognised.
    resaved = choose(holder, upload(holder, w.a, workbook(EXPENSE_ROWS), "Expenses-March.xlsx"))
    r = holder.post(f"/api/v1/datasets/{resaved['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.json()["duplicate"] is True
    assert Expense.objects.filter(business=w.a).count() == count
    assert Expense.objects.filter(business=w.a).aggregate(t=Sum("amount"))["t"] == total
    # A sheet with one new row posts only that row (stable row ids).
    grown = choose(holder, upload(holder, w.a, workbook(EXPENSE_ROWS + [[dt.datetime(2026, 2, 20), "Rent", "Store", 999]]), "more.xlsx"))
    r = holder.post(f"/api/v1/datasets/{grown['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.status_code == 201
    assert (r.json()["rows_posted"], r.json()["rows_duplicate"]) == (1, 4)

    history = holder.get("/api/v1/imports/").json()
    assert len(history) == 2
    assert history[-1]["file"] == "expenses.xlsx"


def test_formulas_are_untrusted_and_bad_cells_are_row_errors(world):
    w = world
    holder = api(w.holder_a)
    rows = EXPENSE_ROWS + [[dt.datetime(2026, 2, 21), "Misc", "Formula row", None], [dt.datetime(2026, 2, 22), "Misc", "Typo", "abc"]]
    content = workbook(rows, formula_cells=[("D6", "=SUM(D2:D5)")])
    ds = choose(holder, upload(holder, w.a, content, "with-formula.xlsx"))
    assert ds["formula_count"] == 1
    errors = {e["row"]: e["errors"] for e in ds["errors"]}
    assert "formula without a saved result" in errors[6][0]
    assert "expected a number" in errors[7][0]
    mapping = {"date": col(ds, "Date"), "amount": col(ds, "Amount")}
    r = holder.post(f"/api/v1/datasets/{ds['id']}/post-expenses/", {"mapping": mapping}, format="json")
    assert r.status_code == 201, r.content
    assert (r.json()["rows_posted"], r.json()["rows_rejected"]) == (4, 2)
    # The formula was never evaluated: nothing like 44751.25 was posted for row 6.
    assert not Expense.objects.filter(description="Formula row").exists()


def test_exports_are_typed_and_guard_against_formula_injection(world):
    w = world
    holder = api(w.holder_a)
    content = workbook(
        [["Date", "Note", "Amount"], [dt.datetime(2026, 1, 1), "ok", 10], [dt.datetime(2026, 1, 2), "placeholder", 20]],
        text_cells=[("B3", '=HYPERLINK("http://example.invalid","click")')],
    )
    ds = choose(holder, upload(holder, w.a, content, "notes.xlsx"))
    x = holder.get(f"/api/v1/datasets/{ds['id']}/export.xlsx")
    assert x.status_code == 200
    assert x["Content-Type"] == XLSX
    ws = load_workbook(io.BytesIO(x.content)).active
    # Columns: sheet row, Date, Note, Amount, Errors.
    assert [c.value for c in ws[1]][:4] == ["Sheet row", "Date", "Note", "Amount"]
    assert ws["C2"].value == "ok"
    assert isinstance(ws["D2"].value, (int, float)) and ws["D2"].value == 10
    assert isinstance(ws["B2"].value, dt.datetime) and ws["B2"].is_date
    injected = ws["C3"]
    assert injected.data_type == "s" and injected.value.startswith("=HYPERLINK")
    assert injected.quotePrefix is True


def test_boss_workbook_has_one_sheet_per_business(world):
    w = world
    api(w.holder_a).post("/api/v1/expenses/", {"business": w.a.id, "amount": "100", "category": "Rent"}, format="json")
    api(w.holder_b).post("/api/v1/expenses/", {"business": w.b.id, "amount": "250", "category": "Rent"}, format="json")
    x = api(w.boss).get("/api/v1/exports/dashboard.xlsx")
    assert x.status_code == 200
    wb = load_workbook(io.BytesIO(x.content))
    assert wb.sheetnames == ["Summary", "ALP Alpha", "BRV Bravo"]
    s = {r[0].value: [c.value for c in r[2:]] for r in wb["Summary"].iter_rows(min_row=6) if r[0].value}
    assert s["Operating expenses"] == [350, 100, 250]
    d = api(w.boss).get("/api/v1/dashboard/summary/").json()
    assert Decimal(d["totals"]["operating_expenses"]) == Decimal(str(s["Operating expenses"][0]))
    # A seller's export has sales figures only.
    x = api(w.seller_a1).get("/api/v1/exports/dashboard.xlsx")
    assert x.status_code == 200
    labels = [r[0].value for r in load_workbook(io.BytesIO(x.content))["Summary"].iter_rows(min_row=6) if r[0].value]
    assert "Gross profit" not in labels and "Net invoiced sales" in labels
    # Operations staff have no dashboard export.
    assert api(w.ops_a).get("/api/v1/exports/dashboard.xlsx").status_code == 403


def test_non_xlsx_upload_is_refused(world):
    r = api(world.seller_a1).post(
        "/api/v1/datasets/",
        {"business": world.a.id, "file": SimpleUploadedFile("data.csv", b"a,b\n1,2\n", content_type="text/csv")},
        format="multipart",
    )
    assert r.status_code == 400
