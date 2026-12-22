"""Shared fixtures (backend-design §10).

The app is always built from the `settings` fixture (tmp paths), never from the
module-level `app.main.app`.
"""

import copy
import json
from datetime import date
from io import BytesIO
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from app.core.config import Settings

FIXED_TODAY = date(2026, 12, 22)

# Ground-truth style fields served by FakeProvider when the uploaded file name's stem
# matches (FakeProvider looks up sha256 first, then the file-name stem).
GOOD_FIELDS = {
    "vendor_name": "Sharma Traders Pvt Ltd",
    "vendor_gstin": "27AAPFU0939F1ZV",
    "invoice_number": "ST/2026/1042",
    "invoice_date": "2026-12-15",
    "currency": "INR",
    "line_items": [
        {"description": "A4 copier paper (ream)", "quantity": 10, "unit_price": 500.0,
         "amount": 5000.0},
        {"description": "Toner cartridge 88A", "quantity": 2, "unit_price": 1250.0,
         "amount": 2500.0},
    ],
    "subtotal": 7500.0,
    "tax_total": 1350.0,
    "total": 8850.0,
}
# total is 500 too high -> total_mismatch -> needs_review
BAD_FIELDS = {**copy.deepcopy(GOOD_FIELDS), "vendor_name": "=HYPERLINK(\"x\")",
              "invoice_number": "BAD-1", "total": 9350.0}
USD_FIELDS = {
    "vendor_name": "Northwind Cloud LLC",
    "vendor_gstin": None,
    "invoice_number": "NW-INV-88213",
    "invoice_date": "2026-12-01",
    "currency": "USD",
    "line_items": [
        {"description": "Pro plan seat", "quantity": 5, "unit_price": 24.0, "amount": 120.0},
    ],
    "subtotal": 120.0,
    "tax_total": 0.0,
    "total": 120.0,
}
GT_FILES = {"good": GOOD_FIELDS, "bad": BAD_FIELDS, "usd": USD_FIELDS}


def _image_bytes(fmt: str, color=(255, 255, 255), size=(64, 48)) -> bytes:
    buf = BytesIO()
    Image.new("RGB", size, color).save(buf, fmt)
    return buf.getvalue()


def png_bytes(color=(255, 255, 255)) -> bytes:
    return _image_bytes("PNG", color)


def jpeg_bytes() -> bytes:
    return _image_bytes("JPEG", (200, 10, 10))


def webp_bytes() -> bytes:
    return _image_bytes("WEBP", (10, 200, 10))


def pdf_bytes() -> bytes:
    return _image_bytes("PDF", (250, 250, 250), (200, 280))


def make_eval_dir(root: Path) -> Path:
    """Write ground-truth JSON + PNG pairs that FakeProvider indexes (evals/data format)."""
    data = root / "data"
    data.mkdir(parents=True, exist_ok=True)
    for i, (stem, fields) in enumerate(GT_FILES.items()):
        (data / f"{stem}.png").write_bytes(png_bytes((i * 40, 100, 200)))
        gt = {"id": stem, "file": f"{stem}.png", "layout": "classic", "gst": True,
              "fields": fields, "expected_status": "auto_approved", "injected_errors": [],
              "notes": "test fixture"}
        (data / f"{stem}.json").write_text(json.dumps(gt), encoding="utf-8")
    return root


@pytest.fixture
def fixed_today() -> date:
    return FIXED_TODAY


@pytest.fixture
def settings(tmp_path) -> Settings:
    evals_dir = make_eval_dir(tmp_path / "evals")
    return Settings(
        _env_file=None,
        llm_provider="fake",
        db_url=f"sqlite:///{(tmp_path / 't.db').as_posix()}",
        upload_dir=tmp_path / "up",
        evals_dir=evals_dir,
        fake_latency_ms=0,
        llm_backoff_base_s=0,
        cors_origins="http://localhost:8080",
    )


@pytest.fixture
def app(settings, fixed_today):
    from app.llm.fake import FakeProvider
    from app.main import create_app

    return create_app(settings, provider=FakeProvider(settings.evals_dir / "data", 0),
                      today_fn=lambda: fixed_today)


@pytest.fixture
def client(app):
    with TestClient(app) as c:
        yield c


@pytest.fixture
def upload(client):
    """upload(stem) -> response; uses a fresh PNG named '<stem>.png' (GT stem lookup)."""
    counter = {"n": 0}

    def _upload(stem: str = "good", data: bytes | None = None, content_type="image/png"):
        counter["n"] += 1
        body = data if data is not None else png_bytes((counter["n"] % 256, 7, 9))
        return client.post("/invoices", files={"file": (f"{stem}.png", body, content_type)})

    return _upload
