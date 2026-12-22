"""Excel export (backend-design §8.6, contract 1.1.0 GET /invoices/export.xlsx).

Pure functions: the workbook is built in memory with openpyxl and returned as bytes.
"""

import re
from datetime import date, datetime
from decimal import Decimal
from io import BytesIO
from typing import Any

from openpyxl import Workbook
from openpyxl.cell.cell import ILLEGAL_CHARACTERS_RE
from openpyxl.styles import Font
from openpyxl.utils import get_column_letter
from openpyxl.worksheet.worksheet import Worksheet

from app.schemas import Invoice

XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
INVOICE_COLUMNS = ["id", "status", "vendor_name", "vendor_gstin", "invoice_number", "invoice_date",
                   "currency", "subtotal", "tax_total", "total", "issue_count", "issue_codes",
                   "created_at", "approved_at"]
LINE_COLUMNS = ["invoice_id", "invoice_number", "index", "description", "quantity", "unit_price",
                "amount"]
INR_FORMAT = '"₹"#,##0.00'
MONEY_FORMAT = "#,##0.00"
DATE_FORMAT = "yyyy-mm-dd"
DATETIME_FORMAT = "yyyy-mm-dd hh:mm:ss"
MAX_WIDTH = 60

_ISO_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_FORMULA_START = ("=", "+", "-", "@")

# (value, number_format or None, is_money)
_Cell = tuple[Any, str | None, bool]


def export_filename(today: date) -> str:
    return f"invoices-{today:%Y%m%d}.xlsx"


def _money_format(currency: str | None) -> str:
    return INR_FORMAT if currency in (None, "INR") else MONEY_FORMAT


def _money(v: Decimal | None, fmt: str) -> _Cell:
    return (None if v is None else float(v), fmt, True)


def _text(v: Any) -> _Cell:
    return (v, None, False)


def _invoice_date(v: str | None) -> _Cell:
    if v is None:
        return (None, None, False)
    if _ISO_DATE.match(v):
        try:
            return (date.fromisoformat(v), DATE_FORMAT, False)
        except ValueError:
            pass
    return (v, None, False)


def _naive_utc(dt: datetime | None) -> _Cell:
    if dt is None:
        return (None, None, False)
    return (dt.replace(tzinfo=None, microsecond=0), DATETIME_FORMAT, False)


def _display_text(value: Any, is_money: bool) -> str:
    if value is None:
        return ""
    if is_money:
        return f"{value:,.2f}"
    if isinstance(value, datetime):
        return value.strftime("%Y-%m-%d %H:%M:%S")
    if isinstance(value, date):
        return value.strftime("%Y-%m-%d")
    return str(value)


def _invoice_row(inv: Invoice) -> list[_Cell]:
    f = inv.fields
    fmt = _money_format(f.currency)
    codes = ", ".join(dict.fromkeys(i.code for i in inv.issues)) or None
    return [
        _text(inv.id), _text(inv.status), _text(f.vendor_name), _text(f.vendor_gstin),
        _text(f.invoice_number), _invoice_date(f.invoice_date), _text(f.currency),
        _money(f.subtotal, fmt), _money(f.tax_total, fmt), _money(f.total, fmt),
        _text(len(inv.issues)), _text(codes),
        _naive_utc(inv.created_at), _naive_utc(inv.approved_at),
    ]


def _line_rows(inv: Invoice) -> list[list[_Cell]]:
    fmt = _money_format(inv.fields.currency)
    rows = []
    for index, li in enumerate(inv.fields.line_items):
        rows.append([
            _text(inv.id), _text(inv.fields.invoice_number), _text(index), _text(li.description),
            _text(None if li.quantity is None else float(li.quantity)),
            _money(li.unit_price, fmt), _money(li.amount, fmt),
        ])
    return rows


def _write_sheet(ws: Worksheet, headers: list[str], rows: list[list[_Cell]]) -> None:
    bold = Font(bold=True)
    widths = [len(h) for h in headers]
    for c, h in enumerate(headers, start=1):
        ws.cell(row=1, column=c, value=h).font = bold
    for r, row in enumerate(rows, start=2):
        for c, (value, fmt, is_money) in enumerate(row, start=1):
            if isinstance(value, str):
                value = ILLEGAL_CHARACTERS_RE.sub("", value)
            cell = ws.cell(row=r, column=c, value=value)
            if isinstance(value, str) and value.startswith(_FORMULA_START):
                cell.data_type = "s"  # never evaluated as a formula (injection guard)
            if fmt is not None:
                cell.number_format = fmt
            widths[c - 1] = max(widths[c - 1], len(_display_text(value, is_money)))
    ncols, nrows = len(headers), len(rows) + 1
    ws.freeze_panes = "A2"
    ws.auto_filter.ref = f"A1:{get_column_letter(ncols)}{max(1, nrows)}"
    for c, w in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(c)].width = min(MAX_WIDTH, w + 2)


def build_workbook(invoices: list[Invoice]) -> bytes:
    wb = Workbook()
    ws_inv = wb.active
    ws_inv.title = "Invoices"
    ws_lines = wb.create_sheet("Line items")
    _write_sheet(ws_inv, INVOICE_COLUMNS, [_invoice_row(inv) for inv in invoices])
    _write_sheet(ws_lines, LINE_COLUMNS, [r for inv in invoices for r in _line_rows(inv)])
    buf = BytesIO()
    wb.save(buf)
    return buf.getvalue()
