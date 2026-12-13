# ========================================================================
# EXCEL EXPORTS START
# ========================================================================
"""Excel (.xlsx) exports.

- Numbers are written as numbers and dates as dates, so the file can be totalled and
  filtered in Excel.
- Text that Excel could treat as a formula (starting with = + - @, tab or carriage
  return) is written as plain text with a quote prefix, never as a formula.
- An export uses the same scope, filters and figure functions as the screen it comes
  from, so its totals match the dashboard.
"""

import datetime as dt
import io
from decimal import Decimal

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

from core.api import iso

from . import dashboards
from .excel import cell_value

MONEY_FORMAT = "#,##0.00"
PIECES_FORMAT = "#,##0"
DATE_FORMAT = "yyyy-mm-dd"
FORMULA_START = ("=", "+", "-", "@", "\t", "\r")
HEADER_FILL = PatternFill("solid", fgColor="DDE7F0")
BOLD = Font(bold=True)


def put(ws, row, col, value, number_format=None):
    cell = ws.cell(row=row, column=col)
    if value is None:
        return cell
    if isinstance(value, bool):
        cell.value = "Yes" if value else "No"
    elif isinstance(value, Decimal):
        cell.value = value
        cell.number_format = number_format or MONEY_FORMAT
    elif isinstance(value, int):
        cell.value = value
        cell.number_format = number_format or PIECES_FORMAT
    elif isinstance(value, float):
        cell.value = value
        if number_format:
            cell.number_format = number_format
    elif isinstance(value, dt.datetime):
        cell.value = value.replace(tzinfo=None)
        cell.number_format = "yyyy-mm-dd hh:mm"
    elif isinstance(value, dt.date):
        cell.value = value
        cell.number_format = DATE_FORMAT
    else:
        text = str(value)
        cell.value = text
        cell.data_type = "s"  # never a formula, whatever the text starts with
        if text.startswith(FORMULA_START):
            cell.quotePrefix = True
    return cell


def header(ws, row, titles):
    for i, title in enumerate(titles, 1):
        c = put(ws, row, i, title)
        c.font, c.fill = BOLD, HEADER_FILL
        c.alignment = Alignment(wrap_text=True, vertical="top")


def widths(ws, sizes):
    for i, w in enumerate(sizes, 1):
        ws.column_dimensions[get_column_letter(i)].width = w


def to_bytes(wb: Workbook) -> bytes:
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


def _value(key, v):
    if v is None:
        return None
    if key in dashboards.UNITS:
        return int(v)
    return Decimal(str(v))


def _title(text: str) -> str:
    bad = '[]:*?/\\'
    clean = "".join("-" if ch in bad else ch for ch in text).strip("'")
    return clean[:31] or "Sheet"


def dashboard_workbook(scope: dashboards.Scope, start, end) -> bytes:
    """Summary sheet with the consolidated totals and one column per business, then one
    sheet per business with its figures and monthly table."""
    company = scope.user.company
    per = dashboards.figures(scope, start, end)
    total = dashboards.consolidate(per, scope.keys)
    wb = Workbook()
    ws = wb.active
    ws.title = "Summary"
    put(ws, 1, 1, f"{company.name} — dashboard").font = Font(bold=True, size=14)
    put(ws, 2, 1, f"Period {start.isoformat()} to {end.isoformat()} · currency {company.currency} · pieces in pcs")
    put(ws, 3, 1, f"Generated {iso(dt.datetime.now(dt.timezone.utc))} (UTC)")
    names = [scope.businesses[b].name for b in scope.all_ids]
    header(ws, 5, ["Figure", "Unit", "All businesses in this export", *names])
    row = 6
    for key in scope.keys:
        put(ws, row, 1, dashboards.LABELS[key])
        put(ws, row, 2, dashboards.UNITS.get(key, company.currency))
        value = total.get(key)
        put(ws, row, 3, _value(key, value) if value is not None else "Missing cost data")
        for j, bid in enumerate(scope.all_ids):
            if key in per[bid]:
                v = per[bid][key]
                put(ws, row, 4 + j, _value(key, v) if v is not None else "Missing cost data")
            else:
                put(ws, row, 4 + j, "Not in your role")
        row += 1
    if total.get("cost_missing_orders"):
        row += 1
        put(ws, row, 1, "Orders sold without cost data: " + ", ".join(total["cost_missing_orders"]))
    widths(ws, [34, 8, 22, *([20] * len(names))])
    ws.freeze_panes = "A6"

    for bid in scope.all_ids:
        b = scope.businesses[bid]
        sheet = wb.create_sheet(_title(f"{b.code} {b.name}"))
        put(sheet, 1, 1, b.name).font = Font(bold=True, size=13)
        put(sheet, 2, 1, f"Period {start.isoformat()} to {end.isoformat()} · {company.currency}")
        header(sheet, 4, ["Figure", "Unit", "Value"])
        r = 5
        for key in scope.keys_for(bid):
            put(sheet, r, 1, dashboards.LABELS[key])
            put(sheet, r, 2, dashboards.UNITS.get(key, company.currency))
            v = per[bid][key]
            put(sheet, r, 3, _value(key, v) if v is not None else "Missing cost data")
            r += 1
        single = dashboards.Scope(scope.user, bid)
        monthly = dashboards.monthly(single, start, end)["points"]
        r += 1
        cols = ["Month", "Net sales", "Units sold", "Cash collected"]
        keys = ["net_sales", "units_sold", "cash_collected"]
        if bid in scope.finance_ids:
            cols += ["Cost of units sold", "Gross profit", "Operating expenses", "Operating profit", "Capital balance"]
            keys += ["cost_of_sales", "gross_profit", "operating_expenses", "operating_profit", "capital_balance"]
        header(sheet, r, cols)
        for point in monthly:
            r += 1
            put(sheet, r, 1, point["month"])
            for j, key in enumerate(keys, 2):
                v = point.get(key)
                put(sheet, r, j, _value(key, v) if v is not None else "Missing cost data")
        widths(sheet, [30, 16, 14, 16, 18, 16, 18, 18, 16])
    return to_bytes(wb)


def invoices_workbook(business_ids, start, end, currency) -> bytes:
    from sales.models import Invoice
    from sales.services import invoice_balance, invoice_credits, invoice_paid

    wb = Workbook()
    ws = wb.active
    ws.title = "Invoices"
    header(ws, 1, ["Invoice", "Business", "Issue date", "Due date", "Buyer", "Order", "Pieces", f"Total ({currency})",
                   f"Credited ({currency})", f"Paid ({currency})", f"Balance ({currency})"])
    r = 1
    qs = Invoice.objects.filter(business_id__in=business_ids, issue_date__gte=start, issue_date__lte=end).select_related("business", "buyer", "order")
    for inv in qs.order_by("issue_date", "id"):
        r += 1
        pieces = sum(l.quantity for l in inv.lines.all())
        for j, v in enumerate(
            [inv.number, inv.business.name, inv.issue_date, inv.due_date, inv.buyer.name, inv.order.number, pieces, inv.total,
             invoice_credits(inv), invoice_paid(inv), invoice_balance(inv)], 1
        ):
            put(ws, r, j, v)
    widths(ws, [18, 18, 12, 12, 26, 18, 10, 16, 16, 16, 16])
    ws.freeze_panes = "A2"
    return to_bytes(wb)


def expenses_workbook(business_ids, start, end, currency) -> bytes:
    from finance.models import Expense

    wb = Workbook()
    ws = wb.active
    ws.title = "Expenses"
    header(ws, 1, ["Date", "Business", "Kind", "Category", "Description", "Order", f"Amount ({currency})", "Paid", "Imported", "Reversed"])
    r = 1
    qs = Expense.objects.filter(business_id__in=business_ids, incurred_on__gte=start, incurred_on__lte=end).select_related("business", "order")
    for x in qs.order_by("incurred_on", "id"):
        r += 1
        for j, v in enumerate(
            [x.incurred_on, x.business.name, x.get_kind_display(), x.category, x.description, x.order.number if x.order_id else "",
             x.amount, x.paid, x.import_batch_id is not None, x.reversed_at is not None], 1
        ):
            put(ws, r, j, v)
    widths(ws, [12, 18, 22, 18, 40, 16, 16, 8, 10, 10])
    ws.freeze_panes = "A2"
    return to_bytes(wb)


def dataset_workbook(dataset) -> bytes:
    """An analysis dataset written back out with its types and row errors."""
    wb = Workbook()
    ws = wb.active
    ws.title = _title(dataset.sheet_name or "Data")
    header(ws, 1, ["Sheet row", *[c["name"] for c in dataset.columns], "Errors"])
    r = 1
    for row in dataset.rows.iterator():
        r += 1
        put(ws, r, 1, row.row_number)
        for j, cell in enumerate(row.values, 2):
            v = cell_value(cell)
            put(ws, r, j, v, number_format="General" if isinstance(v, Decimal) else None)
        put(ws, r, len(dataset.columns) + 2, "; ".join(row.errors) if row.errors else None)
    ws.freeze_panes = "B2"
    return to_bytes(wb)

# ========================================================================
# EXCEL EXPORTS END
# ========================================================================
