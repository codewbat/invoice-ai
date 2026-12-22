from datetime import date, datetime
from io import BytesIO

import openpyxl
import pytest

from app.services.export_service import (
    INR_FORMAT,
    INVOICE_COLUMNS,
    LINE_COLUMNS,
    MONEY_FORMAT,
    XLSX_MIME,
)

URL = "/invoices/export.xlsx"


def _wb(r):
    return openpyxl.load_workbook(BytesIO(r.content))


def _header(ws):
    return [c.value for c in ws[1]]


def _rows(ws):
    return [dict(zip(_header(ws), [c.value for c in row], strict=True))
            for row in ws.iter_rows(min_row=2)]


def test_empty_db_headers_only(client):
    r = client.get(URL)
    assert r.status_code == 200
    assert r.headers["content-type"] == XLSX_MIME
    assert r.headers["content-disposition"] == 'attachment; filename="invoices-20261222.xlsx"'
    assert r.headers["x-invoice-count"] == "0"
    wb = _wb(r)
    assert wb.sheetnames == ["Invoices", "Line items"]
    inv, lines = wb["Invoices"], wb["Line items"]
    assert _header(inv) == INVOICE_COLUMNS
    assert _header(lines) == LINE_COLUMNS
    assert inv.max_row == 1 and lines.max_row == 1
    assert inv.auto_filter.ref == "A1:N1"
    assert lines.auto_filter.ref == "A1:G1"


def test_two_invoices_rows_and_formats(client, upload):
    good = upload("good").json()
    usd = upload("usd").json()
    r = client.get(URL)
    assert r.status_code == 200
    assert r.headers["x-invoice-count"] == "2"
    wb = _wb(r)
    inv, lines = wb["Invoices"], wb["Line items"]
    n_lines = len(good["fields"]["line_items"]) + len(usd["fields"]["line_items"])
    assert inv.max_row == 2 + 1
    assert lines.max_row == n_lines + 1

    rows = {row["id"]: row for row in _rows(inv)}
    g = rows[good["id"]]
    assert g["status"] == "auto_approved"
    assert g["vendor_name"] == "Sharma Traders Pvt Ltd"
    assert g["vendor_gstin"] == "27AAPFU0939F1ZV"
    assert g["invoice_date"] == datetime(2026, 12, 15)  # openpyxl reads date cells as datetime
    assert g["currency"] == "INR"
    assert (g["subtotal"], g["tax_total"], g["total"]) == (7500, 1350, 8850)
    assert g["issue_count"] == 0 and g["issue_codes"] is None
    assert g["created_at"] == datetime.fromisoformat(good["created_at"].rstrip("Z"))
    assert g["approved_at"] is None

    # header bold, frozen, autofilter over header + data
    for ws, ncols_letter, nrows in ((inv, "N", 3), (lines, "G", n_lines + 1)):
        assert all(c.font.bold for c in ws[1])
        assert ws.freeze_panes == "A2"
        assert ws.auto_filter.ref == f"A1:{ncols_letter}{nrows}"

    # money formats: INR (or null currency) -> rupee format, else plain
    by_id_row = {inv.cell(row=i, column=1).value: i for i in range(2, inv.max_row + 1)}
    total_col = INVOICE_COLUMNS.index("total") + 1
    date_col = INVOICE_COLUMNS.index("invoice_date") + 1
    created_col = INVOICE_COLUMNS.index("created_at") + 1
    assert inv.cell(row=by_id_row[good["id"]], column=total_col).number_format == INR_FORMAT
    assert inv.cell(row=by_id_row[usd["id"]], column=total_col).number_format == MONEY_FORMAT
    assert inv.cell(row=by_id_row[good["id"]], column=date_col).number_format == "yyyy-mm-dd"
    assert inv.cell(row=by_id_row[good["id"]], column=created_col).number_format == \
        "yyyy-mm-dd hh:mm:ss"

    # line items: same invoice order as sheet 1, 0-based index, money format per currency
    line_rows = _rows(lines)
    order = [row["id"] for row in _rows(inv)]
    assert [lr["invoice_id"] for lr in line_rows] == \
        [i for i in order for _ in range(len({good["id"]: good, usd["id"]: usd}[i]["fields"]
                                             ["line_items"]))]
    first_good = next(lr for lr in line_rows if lr["invoice_id"] == good["id"])
    assert first_good == {"invoice_id": good["id"], "invoice_number": "ST/2026/1042",
                          "index": 0, "description": "A4 copier paper (ream)",
                          "quantity": 10, "unit_price": 500, "amount": 5000}
    amount_col = LINE_COLUMNS.index("amount") + 1
    fmts = {lines.cell(row=i, column=1).value: lines.cell(row=i, column=amount_col).number_format
            for i in range(2, lines.max_row + 1)}
    assert fmts == {good["id"]: INR_FORMAT, usd["id"]: MONEY_FORMAT}

    # column widths fitted and capped
    for ws in (inv, lines):
        for col in "ABCDEFG":
            w = ws.column_dimensions[col].width
            assert w is not None and 0 < w <= 60


def test_newest_first_order(client, upload):
    ids = [upload(s).json()["id"] for s in ("good", "bad", "usd")]
    listed = [i["id"] for i in client.get("/invoices").json()]
    wb = _wb(client.get(URL))
    assert [row["id"] for row in _rows(wb["Invoices"])] == listed
    assert set(listed) == set(ids)


def test_status_filter(client, upload):
    upload("good")
    bad = upload("bad").json()
    assert bad["status"] == "needs_review"
    r = client.get(URL, params={"status": "needs_review"})
    assert r.status_code == 200
    assert r.headers["x-invoice-count"] == "1"
    wb = _wb(r)
    rows = _rows(wb["Invoices"])
    assert [row["id"] for row in rows] == [bad["id"]]
    assert rows[0]["issue_count"] == len(bad["issues"])
    assert rows[0]["issue_codes"] == ", ".join(dict.fromkeys(i["code"] for i in bad["issues"]))
    assert {lr["invoice_id"] for lr in _rows(wb["Line items"])} == {bad["id"]}
    approved = client.get(URL, params={"status": "approved"})
    assert approved.headers["x-invoice-count"] == "0"
    assert _wb(approved)["Invoices"].max_row == 1


def test_formula_injection_is_written_as_text(client, upload):
    bad = upload("bad").json()  # vendor_name starts with "="
    assert bad["fields"]["vendor_name"].startswith("=")
    wb = _wb(client.get(URL))
    col = INVOICE_COLUMNS.index("vendor_name") + 1
    cell = wb["Invoices"].cell(row=2, column=col)
    assert cell.data_type == "s"
    assert cell.value == bad["fields"]["vendor_name"]


@pytest.mark.parametrize("status", ["bogus", "APPROVED", ""])
def test_bad_status_422(client, status):
    r = client.get(URL, params={"status": status})
    assert r.status_code == 422
    assert r.json()["error"]["code"] == "validation_error"


def test_route_not_shadowed_by_invoice_id(client):
    r = client.get(URL)
    assert r.status_code == 200
    assert r.headers["content-type"] == XLSX_MIME
    # a real uuid path still works and other non-uuid ids are still 422
    assert client.get("/invoices/export.csv").status_code == 422


def test_cors_exposes_export_headers(client):
    r = client.get(URL, headers={"Origin": "http://localhost:8080"})
    assert r.status_code == 200
    assert r.headers["access-control-allow-origin"] == "http://localhost:8080"
    exposed = {h.strip().lower() for h in r.headers["access-control-expose-headers"].split(",")}
    assert {"content-disposition", "x-invoice-count"} <= exposed


def test_filename_uses_injected_today(settings):
    from fastapi.testclient import TestClient

    from app.llm.fake import FakeProvider
    from app.main import create_app

    app = create_app(settings, provider=FakeProvider(settings.evals_dir / "data", 0),
                     today_fn=lambda: date(2027, 1, 5))
    with TestClient(app) as c:
        r = c.get(URL)
    assert r.headers["content-disposition"] == 'attachment; filename="invoices-20270105.xlsx"'


def test_export_is_listed_in_openapi(app):
    paths = list(app.openapi()["paths"])
    assert "/invoices/export.xlsx" in paths
    assert paths.index("/invoices/export.xlsx") < paths.index("/invoices/{id}")


# ---- build_workbook as a pure function --------------------------------------------------
def _invoice(**fields_over):
    from app.schemas import Invoice

    fields = {"vendor_name": "-minus vendor", "vendor_gstin": None, "invoice_number": "@1",
              "invoice_date": "05/03/2026", "currency": None,
              "line_items": [{"description": "+plus\x07bell", "quantity": 2.5,
                              "unit_price": 10.0, "amount": 25.0},
                             {"description": None, "quantity": None, "unit_price": None,
                              "amount": None}],
              "subtotal": 25.0, "tax_total": None, "total": 25.0}
    fields.update(fields_over)
    return Invoice.model_validate({
        "id": "11111111-1111-4111-8111-111111111111", "status": "approved",
        "created_at": "2026-12-20T10:00:00Z", "updated_at": "2026-12-21T10:00:00Z",
        "approved_at": "2026-12-21T10:00:00Z", "file_name": "a.png", "mime_type": "image/png",
        "fields": fields, "field_confidence": {},
        "issues": [{"field": "total", "code": "total_mismatch", "message": "m"},
                   {"field": "subtotal", "code": "subtotal_mismatch", "message": "m"},
                   {"field": "total", "code": "total_mismatch", "message": "m2"}],
        "model": "fake", "latency_ms": 1})


def test_build_workbook_pure_edge_cases():
    from app.services.export_service import build_workbook, export_filename

    assert export_filename(date(2026, 1, 2)) == "invoices-20260102.xlsx"
    wb = openpyxl.load_workbook(BytesIO(build_workbook([_invoice()])))
    row = _rows(wb["Invoices"])[0]
    assert row["invoice_date"] == "05/03/2026"  # not ISO -> raw string
    assert row["vendor_name"] == "-minus vendor" and row["invoice_number"] == "@1"
    assert row["issue_count"] == 3
    assert row["issue_codes"] == "total_mismatch, subtotal_mismatch"
    assert row["tax_total"] is None
    assert row["approved_at"] == datetime(2026, 12, 21, 10, 0, 0)
    ws = wb["Invoices"]
    assert ws.cell(row=2, column=INVOICE_COLUMNS.index("total") + 1).number_format == INR_FORMAT
    assert ws.cell(row=2, column=INVOICE_COLUMNS.index("vendor_name") + 1).data_type == "s"
    lines = _rows(wb["Line items"])
    assert [lr["index"] for lr in lines] == [0, 1]
    assert lines[0]["description"] == "+plusbell"  # illegal control char stripped
    assert lines[0]["quantity"] == 2.5
    assert lines[1]["quantity"] is None and lines[1]["amount"] is None


def test_build_workbook_invalid_iso_date_kept_as_text_and_width_cap():
    from app.services.export_service import build_workbook

    wb = openpyxl.load_workbook(BytesIO(build_workbook(
        [_invoice(invoice_date="2026-02-30", vendor_name="V" * 300, currency="EUR")])))
    ws = wb["Invoices"]
    assert _rows(ws)[0]["invoice_date"] == "2026-02-30"
    col = openpyxl.utils.get_column_letter(INVOICE_COLUMNS.index("vendor_name") + 1)
    assert ws.column_dimensions[col].width == 60
    assert ws.cell(row=2, column=INVOICE_COLUMNS.index("total") + 1).number_format == MONEY_FORMAT
