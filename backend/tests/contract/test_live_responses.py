"""Drive the real app (TestClient, FakeProvider, tmp DB) and validate every JSON body
against contract/openapi.yaml (backend-design §10)."""

from io import BytesIO
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from app.core.exceptions import LLMError
from app.llm.base import ExtractionRequest, ExtractionResult
from app.main import create_app
from tests.conftest import pdf_bytes, png_bytes
from tests.contract._schema import assert_valid


def _err(r, status: int, code: str):
    assert r.status_code == status, r.text
    assert r.headers["content-type"].startswith("application/json")
    body = r.json()
    assert_valid("Error", body)
    assert body["error"]["code"] == code
    return body


def _ok(r, status: int, schema: str, *, array: bool = False):
    assert r.status_code == status, r.text
    body = r.json()
    assert_valid(schema, body, array=array)
    return body


def test_health(client):
    body = _ok(client.get("/health"), 200, "Health")
    assert body["demo_mode"] is True and body["model"] == "fake"


def test_upload_list_get_patch_approve_stats(client):
    good = client.post("/invoices", files={"file": ("good.png", png_bytes((1, 2, 3)),
                                                    "image/png")})
    inv = _ok(good, 201, "Invoice")
    assert inv["status"] == "auto_approved"
    assert good.headers["location"].endswith(f"/invoices/{inv['id']}")

    pdf = _ok(client.post("/invoices", files={"file": ("usd.pdf", pdf_bytes(),
                                                       "application/pdf")}), 201, "Invoice")
    assert pdf["mime_type"] == "application/pdf"

    bad = _ok(client.post("/invoices", files={"file": ("bad.png", png_bytes((9, 9, 9)),
                                                       "image/png")}), 201, "Invoice")
    assert bad["status"] == "needs_review"
    assert any(i["code"] == "total_mismatch" for i in bad["issues"])

    listed = _ok(client.get("/invoices"), 200, "Invoice", array=True)
    assert {i["id"] for i in listed} == {inv["id"], pdf["id"], bad["id"]}
    review = _ok(client.get("/invoices", params={"status": "needs_review", "limit": 5}), 200,
                 "Invoice", array=True)
    assert [i["id"] for i in review] == [bad["id"]]
    _ok(client.get("/invoices", params={"limit": 1, "offset": 1}), 200, "Invoice", array=True)

    _ok(client.get(f"/invoices/{inv['id']}"), 200, "Invoice")

    patched = _ok(client.patch(f"/invoices/{bad['id']}",
                               json={"fields": {"total": 8850.0, "vendor_gstin": None}}),
                  200, "Invoice")
    assert patched["field_confidence"]["total"] == 1.0
    assert not any(i["code"] == "total_mismatch" for i in patched["issues"])

    approved = _ok(client.post(f"/invoices/{bad['id']}/approve"), 200, "Invoice")
    assert approved["status"] == "approved" and approved["approved_at"]
    _err(client.post(f"/invoices/{bad['id']}/approve"), 409, "invalid_state")
    _err(client.patch(f"/invoices/{bad['id']}", json={"fields": {"total": 1.0}}), 409,
         "invalid_state")

    f = client.get(f"/invoices/{inv['id']}/file")
    assert f.status_code == 200 and f.headers["content-type"] == "image/png"

    stats = _ok(client.get("/stats"), 200, "Stats")
    assert stats["invoice_count"] == 3
    assert stats["by_status"]["approved"] == 1


def test_export_ok_and_bad_status(client):
    client.post("/invoices", files={"file": ("good.png", png_bytes((4, 5, 6)), "image/png")})
    r = client.get("/invoices/export.xlsx")
    assert r.status_code == 200
    assert r.headers["content-type"].startswith(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    assert r.headers["x-invoice-count"] == "1"
    assert 'filename="invoices-' in r.headers["content-disposition"]
    import openpyxl

    wb = openpyxl.load_workbook(BytesIO(r.content))
    assert wb.sheetnames == ["Invoices", "Line items"]
    _err(client.get("/invoices/export.xlsx", params={"status": "bogus"}), 422,
         "validation_error")


@pytest.mark.parametrize(("kwargs", "status", "code"), [
    ({"data": {"note": "no file"}}, 400, "missing_file"),
    ({"files": {"file": ("e.png", b"", "image/png")}}, 400, "empty_file"),
    ({"files": {"file": ("c.png", b"\x89PNG\r\n\x1a\n" + b"garbage" * 20, "image/png")}},
     400, "corrupt_file"),
    ({"files": {"file": ("t.txt", b"hello world, not an invoice", "text/plain")}},
     415, "unsupported_file_type"),
])
def test_upload_errors(client, kwargs, status, code):
    body = _err(client.post("/invoices", **kwargs), status, code)
    if code == "unsupported_file_type":
        assert {"received", "allowed"} <= set(body["error"]["details"])


def test_upload_too_large(client, settings):
    big = b"\x89PNG\r\n\x1a\n" + b"0" * settings.max_upload_bytes
    _err(client.post("/invoices", files={"file": ("big.png", big, "image/png")}), 413,
         "file_too_large")


def test_not_found_and_request_validation(client):
    missing = str(uuid4())
    _err(client.get(f"/invoices/{missing}"), 404, "not_found")
    _err(client.post(f"/invoices/{missing}/approve"), 404, "not_found")
    _err(client.get(f"/invoices/{missing}/file"), 404, "not_found")
    _err(client.patch(f"/invoices/{missing}", json={"fields": {"total": 1.0}}), 404,
         "not_found")
    _err(client.get("/invoices/not-a-uuid"), 422, "validation_error")
    _err(client.get("/invoices", params={"limit": 0}), 422, "validation_error")
    _err(client.get("/invoices", params={"status": "bogus"}), 422, "validation_error")
    inv = client.post("/invoices", files={"file": ("good.png", png_bytes((7, 7, 7)),
                                                   "image/png")}).json()
    _err(client.patch(f"/invoices/{inv['id']}", json={"fields": {}}), 422, "validation_error")
    _err(client.patch(f"/invoices/{inv['id']}", json={"fields": {"line_items": None}}), 422,
         "validation_error")
    _err(client.patch(f"/invoices/{inv['id']}", json={"fields": {"nope": 1}}), 422,
         "validation_error")


class _FailingProvider:
    model_id = "always-fail"

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        raise LLMError("provider down", retryable=False)


def test_extraction_failed_502(settings):
    with TestClient(create_app(settings, provider=_FailingProvider())) as c:
        body = _err(c.post("/invoices", files={"file": ("x.png", png_bytes(), "image/png")}),
                    502, "extraction_failed")
        assert body["error"]["details"]["attempts"] == 1
