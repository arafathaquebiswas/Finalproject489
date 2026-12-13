# ========================================================================
# EXCEL SHEETS START
# ========================================================================
"""Reading uploaded .xlsx files, charting them, and posting rows to the accounts.

Workbooks are untrusted input:
- The zip is checked for size before parsing, and XML is parsed with defusedxml.
- Formulas are never evaluated. A formula cell uses the result Excel saved with the
  file; a formula with no saved result is reported as a row error. Formula text is not
  stored.
- Cell types are kept: numbers, dates and text are stored separately, and a cell whose
  type does not match its column is a row error rather than a silent zero.
"""

import datetime as dt
import hashlib
import json
import re
import zipfile
from collections import Counter, defaultdict
from decimal import Decimal, InvalidOperation

import openpyxl
from django.db import IntegrityError, transaction
from rest_framework.exceptions import PermissionDenied

from core.access import Cap, has_cap
from core.api import fail
from core.audit import audit
from core.money import ZERO, money, money_str

from .models import Dataset, DatasetRow, ImportBatch

MAX_ROWS = 20_000
MAX_COLS = 60
MAX_UNCOMPRESSED = 200 * 1024 * 1024
MAX_RATIO = 150
NUMERIC_TEXT = re.compile(r"^\s*-?\(?[\d,]*\.?\d+\)?\s*$")
AGGREGATIONS = ("sum", "count", "avg", "min", "max")
BUCKETS = ("day", "month", "quarter", "year")


# ---------------------------------------------------------------- reading


def _check_zip(handle) -> None:
    try:
        with zipfile.ZipFile(handle) as z:
            total = 0
            for info in z.infolist():
                total += info.file_size
                if info.compress_size and info.file_size / info.compress_size > MAX_RATIO and info.file_size > 10 * 1024 * 1024:
                    fail("This workbook is compressed in an unusual way and was not opened.", "file")
            if total > MAX_UNCOMPRESSED:
                fail("This workbook is too large to analyse.", "file")
    except zipfile.BadZipFile:
        fail("This file is not a valid .xlsx workbook.", "file")
    handle.seek(0)


def _open(stored_file, data_only: bool):
    handle = stored_file.file.open("rb")
    _check_zip(handle)
    try:
        return openpyxl.load_workbook(handle, read_only=True, data_only=data_only)
    except Exception:
        fail("This workbook could not be read. Save it again as .xlsx and retry.", "file")


def _display(value) -> str:
    if value is None:
        return ""
    if isinstance(value, dt.datetime):
        return value.date().isoformat() if value.time() == dt.time() else value.isoformat(sep=" ")
    if isinstance(value, dt.date):
        return value.isoformat()
    return str(value)


def list_sheets(stored_file) -> list[dict]:
    wb = _open(stored_file, data_only=True)
    try:
        sheets = []
        for ws in wb.worksheets:
            preview = []
            for row in ws.iter_rows(min_row=1, max_row=6, max_col=12, values_only=True):
                preview.append([_display(v) for v in row])
            sheets.append({"name": ws.title, "rows": ws.max_row or 0, "columns": min(ws.max_column or 0, MAX_COLS), "preview": preview})
        return sheets
    finally:
        wb.close()


def _number(value):
    try:
        if isinstance(value, bool):
            return None
        if isinstance(value, float):
            return Decimal(repr(value))
        if isinstance(value, int):
            return Decimal(value)
        if isinstance(value, str) and NUMERIC_TEXT.match(value):
            text = value.strip().replace(",", "")
            negative = text.startswith("(") and text.endswith(")")
            number = Decimal(text.strip("()"))
            return -number if negative else number
    except InvalidOperation:
        return None
    return None


def _cell(value):
    """Convert a cached cell value to the stored form."""
    if value is None or (isinstance(value, str) and not value.strip()):
        return None
    if isinstance(value, dt.datetime):
        return {"d": value.date().isoformat() if value.time() == dt.time() else value.isoformat()}
    if isinstance(value, dt.date):
        return {"d": value.isoformat()}
    if isinstance(value, dt.time):
        return {"s": value.isoformat()}
    if isinstance(value, bool):
        return {"s": "TRUE" if value else "FALSE"}
    if isinstance(value, (int, float)):
        return {"n": str(_number(value))}
    return {"s": str(value).strip()[:500]}


def _kind(cell):
    return next(iter(cell)) if cell else None


def parse_sheet(dataset: Dataset, sheet_name: str, header_row: int = 1) -> Dataset:
    if sheet_name not in dataset.sheet_names:
        fail("Choose one of the sheets in this workbook.", "sheet")
    if header_row < 1 or header_row > 50:
        fail("The header row must be between 1 and 50.", "header_row")
    values_wb = _open(dataset.file, data_only=True)
    formulas_wb = _open(dataset.file, data_only=False)
    try:
        vs, fs = values_wb[sheet_name], formulas_wb[sheet_name]
        value_rows = vs.iter_rows(min_row=header_row, max_col=MAX_COLS, values_only=True)
        formula_rows = fs.iter_rows(min_row=header_row, max_col=MAX_COLS)
        header = next(value_rows, None)
        next(formula_rows, None)
        if header is None:
            fail("The header row is empty.", "header_row")
        names, seen = [], Counter()
        for i, h in enumerate(header):
            name = _display(h).strip() or f"Column {openpyxl.utils.get_column_letter(i + 1)}"
            seen[name] += 1
            names.append(name if seen[name] == 1 else f"{name} ({seen[name]})")
        raw_rows, formula_total, truncated = [], 0, False
        sheet_row = header_row
        for values, cells in zip(value_rows, formula_rows):
            sheet_row += 1
            if all(v is None or (isinstance(v, str) and not v.strip()) for v in values) and not any(
                getattr(c, "data_type", None) == "f" for c in cells
            ):
                continue
            if len(raw_rows) >= MAX_ROWS:
                truncated = True
                break
            row, errors = [], []
            for i in range(len(names)):
                value = values[i] if i < len(values) else None
                c = cells[i] if i < len(cells) else None
                data_type = getattr(c, "data_type", None)
                if data_type == "f":
                    formula_total += 1
                    if value is None:
                        errors.append(f"{names[i]}: formula without a saved result (open and save the file in Excel)")
                if data_type == "e" or (isinstance(value, str) and value.startswith("#") and value.endswith(("!", "?", "A"))):
                    errors.append(f"{names[i]}: Excel error {value}")
                    value = None
                row.append(_cell(value))
            raw_rows.append((sheet_row, row, errors))
    finally:
        values_wb.close()
        formulas_wb.close()

    # Keep columns that have a header or any value.
    keep = [i for i, n in enumerate(names) if not n.startswith("Column ") or any(r[1][i] for r in raw_rows)]
    names = [names[i] for i in keep]
    columns = []
    for pos, i in enumerate(keep):
        kinds = Counter(_kind(r[1][i]) for r in raw_rows if r[1][i])
        numeric_text = sum(1 for r in raw_rows if _kind(r[1][i]) == "s" and _number(r[1][i]["s"]) is not None)
        total = sum(kinds.values())
        if not total:
            ctype = "empty"
        elif kinds["d"] >= total * 0.6:
            ctype = "date"
        elif kinds["n"] + numeric_text >= total * 0.6 and kinds["n"] > 0:
            ctype = "number"
        else:
            ctype = "text"
        columns.append({"key": f"c{pos}", "name": names[pos], "type": ctype})

    rows, error_count = [], 0
    for sheet_row, row, errors in raw_rows:
        kept = [row[i] for i in keep]
        for col, cell in zip(columns, kept):
            if cell is None:
                continue
            k = _kind(cell)
            if col["type"] == "number" and k != "n":
                n = _number(cell.get("s", "")) if k == "s" else None
                if n is None:
                    errors.append(f"{col['name']}: expected a number, found '{_cell_text(cell)}'")
                else:
                    cell.clear()
                    cell["n"] = str(n)
            elif col["type"] == "date" and k != "d":
                errors.append(f"{col['name']}: expected a date, found '{_cell_text(cell)}'")
        if errors:
            error_count += 1
        rows.append(DatasetRow(dataset=dataset, row_number=sheet_row, values=kept, errors=errors))

    with transaction.atomic():
        dataset.rows.all().delete()
        DatasetRow.objects.bulk_create(rows, batch_size=1000)
        dataset.sheet_name, dataset.header_row = sheet_name, header_row
        dataset.columns, dataset.row_count, dataset.error_count = columns, len(rows), error_count
        dataset.formula_count, dataset.truncated = formula_total, truncated
        dataset.status = Dataset.Status.READY
        dataset.save()
    return dataset


def _cell_text(cell) -> str:
    return "" if not cell else str(next(iter(cell.values())))[:60]


def cell_value(cell):
    """Stored cell to a Python value: Decimal, date or str."""
    if not cell:
        return None
    k, v = next(iter(cell.items()))
    if k == "n":
        return Decimal(v)
    if k == "d":
        return dt.date.fromisoformat(v[:10])
    return v


def column(dataset: Dataset, key: str, name: str = "column") -> tuple[int, dict]:
    for i, c in enumerate(dataset.columns):
        if c["key"] == key:
            return i, c
    fail("Choose a column from this sheet.", name)


def suggest_roles(columns) -> dict:
    """A first guess at which columns hold dates, sales and costs, from their names."""
    words = {
        "date": ("date", "month", "day", "period"),
        "sales": ("sales", "revenue", "turnover", "income", "invoice", "amount"),
        "cost_of_sales": ("cogs", "cost of goods", "cost of sales", "direct cost", "material"),
        "operating_expenses": ("expense", "opex", "overhead", "operating"),
        "category": ("category", "style", "buyer", "customer", "product", "item", "type"),
        "quantity": ("qty", "quantity", "pieces", "pcs", "units"),
    }
    out = {}
    for role, hints in words.items():
        wanted = "date" if role == "date" else "text" if role == "category" else "number"
        for c in columns:
            if c["type"] == wanted and any(h in c["name"].lower() for h in hints) and c["key"] not in out.values():
                out[role] = c["key"]
                break
    return out


# ---------------------------------------------------------------- charts


def _bucket(d: dt.date, bucket: str) -> str:
    if bucket == "day":
        return d.isoformat()
    if bucket == "year":
        return str(d.year)
    if bucket == "quarter":
        return f"{d.year}-Q{(d.month - 1) // 3 + 1}"
    return f"{d.year}-{d.month:02d}"


def chart(dataset: Dataset, x_key: str, measure_key: str | None, agg: str = "sum", bucket: str = "month", top: int = 30) -> dict:
    if dataset.status != Dataset.Status.READY:
        fail("Choose a sheet first.", "sheet")
    if agg not in AGGREGATIONS:
        fail("Choose sum, count, average, minimum or maximum.", "aggregation")
    if bucket not in BUCKETS:
        fail("Group dates by day, month, quarter or year.", "bucket")
    xi, xcol = column(dataset, x_key, "x")
    if xcol["type"] not in ("date", "text", "number"):
        fail("This column is empty.", "x")
    mi, mcol = (None, None)
    if agg != "count":
        if not measure_key:
            fail("Choose the column to add up.", "measure")
        mi, mcol = column(dataset, measure_key, "measure")
        if mcol["type"] != "number":
            fail("The measure must be a column of numbers.", "measure")
    groups: dict[str, list[Decimal]] = defaultdict(list)
    used = excluded = 0
    examples = []
    for r in dataset.rows.only("row_number", "values", "errors").iterator():
        xv = cell_value(r.values[xi]) if xi < len(r.values) else None
        mv = cell_value(r.values[mi]) if mi is not None and mi < len(r.values) else None
        bad = xv is None or (xcol["type"] == "date" and not isinstance(xv, dt.date))
        if mi is not None:
            bad = bad or not isinstance(mv, Decimal)
        if bad:
            excluded += 1
            if len(examples) < 5:
                examples.append({"row": r.row_number, "errors": r.errors or ["Missing value"]})
            continue
        label = _bucket(xv, bucket) if xcol["type"] == "date" else str(xv)
        groups[label].append(mv if mi is not None else Decimal(1))
        used += 1

    def reduce(vals):
        if agg == "sum":
            return sum(vals, ZERO)
        if agg == "count":
            return Decimal(len(vals))
        if agg == "avg":
            return sum(vals, ZERO) / len(vals)
        return min(vals) if agg == "min" else max(vals)

    points = [{"label": k, "value": reduce(v), "rows": len(v)} for k, v in groups.items()]
    if xcol["type"] == "date":
        points.sort(key=lambda p: p["label"])
    else:
        points.sort(key=lambda p: p["value"], reverse=True)
        if len(points) > top:
            rest = points[top:]
            points = points[:top]
            if agg in ("sum", "count"):
                points.append({"label": "Other", "value": sum((p["value"] for p in rest), ZERO), "rows": sum(p["rows"] for p in rest)})
    total = sum((v for vals in groups.values() for v in vals), ZERO) if agg in ("sum", "count") else None
    return {
        "x": {"key": xcol["key"], "name": xcol["name"], "type": xcol["type"]},
        "measure": {"key": mcol["key"], "name": mcol["name"]} if mcol else None,
        "aggregation": agg,
        "bucket": bucket if xcol["type"] == "date" else None,
        "points": [{"label": p["label"], "value": _num(p["value"]), "rows": p["rows"]} for p in points],
        "total": _num(total) if total is not None else None,
        "rows_used": used,
        "rows_excluded": excluded,
        "excluded_examples": examples,
        "source": "analysis",  # never part of the official accounts
    }


def _num(d: Decimal) -> str:
    """Plain decimal text (no exponent), at most 4 decimal places (averages can repeat)."""
    return format(d.quantize(Decimal("0.0001")).normalize(), "f")


def profit_chart(dataset: Dataset, mapping: dict, bucket: str = "month") -> dict:
    """Sales, gross profit and operating profit by period. Without cost columns the sales
    graph is still drawn and the missing costs are named instead of showing a profit."""
    date_key, sales_key = mapping.get("date"), mapping.get("sales")
    if not date_key or not sales_key:
        fail("Choose the date column and the sales column.", "mapping")
    sales = chart(dataset, date_key, sales_key, "sum", bucket)
    missing = []
    cogs = opex = None
    if mapping.get("cost_of_sales"):
        cogs = chart(dataset, date_key, mapping["cost_of_sales"], "sum", bucket)
    else:
        missing.append("Cost of goods sold")
    if mapping.get("operating_expenses"):
        opex = chart(dataset, date_key, mapping["operating_expenses"], "sum", bucket)
    else:
        missing.append("Operating expenses")

    def series(c):
        return {p["label"]: Decimal(p["value"]) for p in c["points"]} if c else {}

    s, c, o = series(sales), series(cogs), series(opex)
    labels = sorted(set(s) | set(c) | set(o))
    points = []
    for label in labels:
        gross = s.get(label, ZERO) - c.get(label, ZERO) if cogs else None
        operating = gross - o.get(label, ZERO) if (gross is not None and opex) else None
        points.append(
            {
                "label": label,
                "sales": money_str(s.get(label, ZERO)),
                "cost_of_sales": money_str(c.get(label, ZERO)) if cogs else None,
                "gross_profit": money_str(gross) if gross is not None else None,
                "operating_expenses": money_str(o.get(label, ZERO)) if opex else None,
                "operating_profit": money_str(operating) if operating is not None else None,
            }
        )
    message = None
    if missing:
        message = (
            "Profit cannot be calculated from this sheet: it has no column for "
            + " or ".join(m.lower() for m in missing)
            + ". The sales graph is shown on its own."
            if not cogs
            else "Gross profit is shown. Operating profit needs a column for operating expenses."
        )
    return {
        "points": points,
        "missing": missing,
        "message": message,
        "profit_available": cogs is not None,
        "rows_excluded": sales["rows_excluded"],
        "source": "analysis",
    }


# ---------------------------------------------------------------- posting


def _canonical(row: dict) -> str:
    return json.dumps(row, sort_keys=True, default=str, separators=(",", ":"))


def post_expenses(user, dataset: Dataset, mapping: dict, paid: bool = True) -> tuple[ImportBatch, bool]:
    """Post the sheet's rows as operating expenses. Returns (batch, created)."""
    from finance.models import Expense
    from finance.services import record_expense

    if not has_cap(user, dataset.business_id, Cap.IMPORTS_POST):
        raise PermissionDenied("You are not permitted to post imported rows to the accounts.")
    if dataset.status != Dataset.Status.READY:
        fail("Choose a sheet first.", "sheet")
    di, dcol = column(dataset, mapping.get("date"), "date")
    ai, acol = column(dataset, mapping.get("amount"), "amount")
    if dcol["type"] != "date":
        fail("The date column must contain dates.", "date")
    if acol["type"] != "number":
        fail("The amount column must contain numbers.", "amount")
    optional = {}
    for role in ("category", "description", "id"):
        if mapping.get(role):
            optional[role] = column(dataset, mapping[role], role)[0]

    valid, rejected = [], []
    for r in dataset.rows.iterator():
        def get(i):
            return cell_value(r.values[i]) if i < len(r.values) else None

        incurred, amount = get(di), get(ai)
        problems = [e for e in r.errors if e.split(":")[0] in {dcol["name"], acol["name"]}]
        if not isinstance(incurred, dt.date):
            problems.append("missing or invalid date")
        if not isinstance(amount, Decimal):
            problems.append("missing or invalid amount")
        elif amount <= 0:
            problems.append("amount must be more than zero")
        if problems:
            rejected.append({"row": r.row_number, "error": "; ".join(problems)})
            continue
        item = {
            "date": incurred.isoformat(),
            "amount": str(money(amount)),
            "category": str(get(optional["category"]) or "")[:80] if "category" in optional else "",
            "description": str(get(optional["description"]) or "")[:300] if "description" in optional else "",
            "id": str(get(optional["id"]) or "") if "id" in optional else "",
        }
        valid.append((r.row_number, item))
    if not valid:
        fail("No rows can be posted. Fix the errors shown and upload the sheet again.", "rows")

    content_hash = hashlib.sha256(
        _canonical({"target": "EXPENSES", "paid": paid, "rows": [v for _, v in valid]}).encode()
    ).hexdigest()
    previous = ImportBatch.objects.filter(business=dataset.business, target=ImportBatch.Target.EXPENSES, content_hash=content_hash).first()
    if previous:
        audit(user, "import.duplicate_refused", previous, business=dataset.business, dataset=dataset.id, file=dataset.file.original_name)
        return previous, False

    occurrences = Counter()
    try:
        with transaction.atomic():
            batch = ImportBatch.objects.create(
                business=dataset.business,
                dataset=dataset,
                target=ImportBatch.Target.EXPENSES,
                content_hash=content_hash,
                file_sha256=dataset.file_sha256,
                original_name=dataset.file.original_name,
                sheet_name=dataset.sheet_name,
                mapping={k: v for k, v in mapping.items() if v},
                rows_total=dataset.row_count,
                rows_rejected=len(rejected),
                rejected=rejected[:500],
                posted_by=user,
            )
            posted = duplicate = 0
            total = ZERO
            for _, item in valid:
                if item["id"]:
                    source_ref = "xl:id:" + hashlib.sha256(item["id"].encode()).hexdigest()[:48]
                else:
                    key = _canonical({k: v for k, v in item.items() if k != "id"})
                    occurrences[key] += 1
                    source_ref = "xl:row:" + hashlib.sha256(f"{key}#{occurrences[key]}".encode()).hexdigest()[:48]
                expense, created = record_expense(
                    user,
                    dataset.business,
                    {
                        "kind": Expense.Kind.OPERATING,
                        "amount": item["amount"],
                        "incurred_on": item["date"],
                        "category": item["category"] or "Imported",
                        "description": item["description"],
                        "paid": paid,
                        "source_ref": source_ref,
                    },
                    import_batch=batch,
                )
                if created:
                    posted += 1
                    total += expense.amount
                else:
                    duplicate += 1
            batch.rows_posted, batch.rows_duplicate, batch.total_posted = posted, duplicate, money(total)
            batch.save(update_fields=["rows_posted", "rows_duplicate", "total_posted"])
            audit(
                user, "import.posted", batch, business=dataset.business,
                file=dataset.file.original_name, posted=posted, duplicate=duplicate, rejected=len(rejected), total=money(total),
            )
    except IntegrityError:
        previous = ImportBatch.objects.filter(business=dataset.business, target=ImportBatch.Target.EXPENSES, content_hash=content_hash).first()
        if previous is None:
            raise
        return previous, False
    return batch, True


def batch_payload(b: ImportBatch) -> dict:
    from core.api import iso, user_brief

    return {
        "id": b.id,
        "business": b.business_id,
        "dataset": b.dataset_id,
        "target": b.target,
        "file": b.original_name,
        "sheet": b.sheet_name,
        "mapping": b.mapping,
        "rows_total": b.rows_total,
        "rows_posted": b.rows_posted,
        "rows_duplicate": b.rows_duplicate,
        "rows_rejected": b.rows_rejected,
        "total_posted": money_str(b.total_posted),
        "rejected": b.rejected[:50],
        "posted_by": user_brief(b.posted_by),
        "posted_at": iso(b.posted_at),
    }

# ========================================================================
# EXCEL SHEETS END
# ========================================================================
