import uuid

from app.schemas import Error, Invoice
from tests.conftest import jpeg_bytes, pdf_bytes, webp_bytes


def _err(r, status, code):
    assert r.status_code == status, r.text
    body = Error.model_validate(r.json())
    assert body.error.code == code
    return body.error


def test_upload_png_201_location_and_body(upload, settings):
    r = upload("good")
    assert r.status_code == 201, r.text
    inv = Invoice.model_validate(r.json())
    assert uuid.UUID(inv.id).version == 4
    assert r.headers["location"] == f"/invoices/{inv.id}"
    assert inv.status == "auto_approved"
    assert inv.issues == []
    assert inv.mime_type == "image/png"
    assert inv.file_name == "good.png"
    assert inv.model == "fake"
    assert inv.approved_at is None
    assert inv.created_at == inv.updated_at
    assert r.json()["created_at"].endswith("Z")
    assert r.json()["fields"]["total"] == 8850.0
    assert r.json()["fields"]["vendor_gstin"] == "27AAPFU0939F1ZV"
    assert set(r.json()["field_confidence"]) <= set(r.json()["fields"])
    stored = list(settings.upload_dir.rglob(f"{inv.id}.png"))
    assert len(stored) == 1


def test_upload_needs_review(upload):
    r = upload("bad")
    assert r.status_code == 201
    inv = r.json()
    assert inv["status"] == "needs_review"
    assert "total_mismatch" in [i["code"] for i in inv["issues"]]


def test_upload_other_formats_use_sniffed_mime(client):
    for name, data, mime in [("good.jpg", jpeg_bytes(), "image/jpeg"),
                             ("good.webp", webp_bytes(), "image/webp"),
                             ("good.pdf", pdf_bytes(), "application/pdf")]:
        # declared content type is wrong on purpose: the server trusts magic bytes
        r = client.post("/invoices", files={"file": (name, data, "application/octet-stream")})
        assert r.status_code == 201, r.text
        assert r.json()["mime_type"] == mime
        assert r.json()["file_name"] == name


def test_upload_sanitizes_file_name(client):
    from tests.conftest import png_bytes
    r = client.post("/invoices",
                    files={"file": ("..\\..\\evil<name>.png", png_bytes(), "image/png")})
    assert r.status_code == 201
    assert r.json()["file_name"] == "evil_name_.png"


def test_missing_file_part(client):
    _err(client.post("/invoices"), 400, "missing_file")
    _err(client.post("/invoices", files={"other": ("a.png", b"x", "image/png")}), 400,
         "missing_file")


def test_file_sent_as_text_field(client):
    err = _err(client.post("/invoices", data={"file": "not a file"}), 400, "missing_file")
    assert err.message == "Multipart part 'file' is required"


def test_empty_file(client):
    _err(client.post("/invoices", files={"file": ("a.png", b"", "image/png")}), 400,
         "empty_file")


def test_corrupt_file(client):
    data = b"\x89PNG\r\n\x1a\n" + b"\x00garbage" * 20
    err = _err(client.post("/invoices", files={"file": ("a.png", data, "image/png")}), 400,
               "corrupt_file")
    assert err.message == "The file could not be read as an image or PDF"
    assert client.get("/invoices").json() == []


def test_too_large(client, settings):
    big = b"\x89PNG\r\n\x1a\n" + b"0" * settings.max_upload_bytes
    err = _err(client.post("/invoices", files={"file": ("a.png", big, "image/png")}), 413,
               "file_too_large")
    assert err.details == {"max_bytes": 10485760}


def test_unsupported_type_matches_contract_example(client):
    r = client.post("/invoices", files={"file": ("a.txt", b"hello", "text/plain")})
    err = _err(r, 415, "unsupported_file_type")
    assert r.json() == {
        "error": {
            "code": "unsupported_file_type",
            "message": "File type text/plain is not supported. Upload a PNG, JPEG, WebP image "
                       "or a PDF.",
            "details": {"received": "text/plain",
                        "allowed": ["image/png", "image/jpeg", "image/webp",
                                    "application/pdf"]},
        }
    }
    assert err.details["received"] == "text/plain"
