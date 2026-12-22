"""FakeProvider (backend-design §5.9): deterministic demo/test provider, no network.

Lookup order: sha256 of the uploaded bytes against the eval ground truth images, then the
file-name stem, else one of three canned invoices (#0 and #2 mirror the contract examples).
"""

import copy
import hashlib
import json
import logging
import time
from collections.abc import Callable
from pathlib import Path
from typing import Any

from app.llm.base import ExtractionRequest, ExtractionResult
from app.schemas import FIELD_KEYS

log = logging.getLogger(__name__)

FAKE_MODEL = "fake"


def _conf(**kw: float) -> dict[str, float]:
    return {k: kw[k] for k in FIELD_KEYS}


def _all_conf(v: float) -> dict[str, float]:
    return {k: v for k in FIELD_KEYS}


CANNED: tuple[dict[str, Any], ...] = (
    # 0: mirrors contract/examples/invoice_auto_approved.json
    {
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
        "confidence": _conf(
            vendor_name=0.98, vendor_gstin=0.95, invoice_number=0.97, invoice_date=0.96,
            currency=0.99, line_items=0.93, subtotal=0.97, tax_total=0.95, total=0.98,
        ),
    },
    # 1: non-GST USD invoice, consistent -> auto_approved
    {
        "vendor_name": "Northwind Cloud LLC",
        "vendor_gstin": None,
        "invoice_number": "NW-INV-88213",
        "invoice_date": "2026-12-01",
        "currency": "USD",
        "line_items": [
            {"description": "Pro plan seat", "quantity": 5, "unit_price": 24.0, "amount": 120.0},
            {"description": "Support add-on", "quantity": 1, "unit_price": 30.0, "amount": 30.0},
        ],
        "subtotal": 150.0,
        "tax_total": 0.0,
        "total": 150.0,
        "confidence": _all_conf(0.93),
    },
    # 2: mirrors contract/examples/invoice_needs_review.json (total_mismatch + low_confidence)
    {
        "vendor_name": "Blue Ocean Supplies",
        "vendor_gstin": "29AABCB1234C1Z5",
        "invoice_number": "BOS-0087",
        "invoice_date": "2026-12-01",
        "currency": "INR",
        "line_items": [
            {"description": "Office chair", "quantity": 3, "unit_price": 400.0, "amount": 1200.0},
            {"description": "Desk lamp", "quantity": 1, "unit_price": 800.0, "amount": 800.0},
        ],
        "subtotal": 2000.0,
        "tax_total": 360.0,
        "total": 2630.0,
        "confidence": _conf(
            vendor_name=0.94, vendor_gstin=0.55, invoice_number=0.9, invoice_date=0.92,
            currency=0.99, line_items=0.88, subtotal=0.91, tax_total=0.9, total=0.86,
        ),
    },
)


def gt_confidence(gt_id: str) -> dict[str, float]:
    """Deterministic 0.90-0.99 confidence per key for a ground-truth invoice."""
    out = {}
    for key in FIELD_KEYS:
        h = int(hashlib.sha256(f"{gt_id}:{key}".encode()).hexdigest()[:4], 16)
        out[key] = round(0.90 + (h % 10) / 100, 2)
    return out


class FakeProvider:
    def __init__(
        self,
        evals_data_dir: Path,
        latency_ms: int = 50,
        sleep_fn: Callable[[float], None] = time.sleep,
    ):
        self._dir = Path(evals_data_dir)
        self._latency_ms = latency_ms
        self._sleep = sleep_fn
        self._by_hash: dict[str, dict[str, Any]] | None = None
        self._by_stem: dict[str, dict[str, Any]] = {}

    @property
    def model_id(self) -> str:
        return FAKE_MODEL

    def _build_index(self) -> None:
        by_hash: dict[str, dict[str, Any]] = {}
        by_stem: dict[str, dict[str, Any]] = {}
        if self._dir.is_dir():
            for jp in sorted(self._dir.glob("*.json")):
                try:
                    gt = json.loads(jp.read_text(encoding="utf-8"))
                    if not isinstance(gt, dict) or not isinstance(gt.get("fields"), dict):
                        continue
                    fname = gt.get("file")
                    if not isinstance(fname, str) or not fname:
                        continue
                    gt.setdefault("id", Path(fname).stem)
                    by_stem[Path(fname).stem.lower()] = gt
                    img = self._dir / fname
                    if img.is_file():
                        by_hash[hashlib.sha256(img.read_bytes()).hexdigest()] = gt
                except (OSError, ValueError) as e:
                    log.warning("FakeProvider: skipping %s (%s)", jp.name, type(e).__name__)
        self._by_hash, self._by_stem = by_hash, by_stem

    def lookup(self, sha256: str, file_name: str) -> dict[str, Any] | None:
        if self._by_hash is None:
            self._build_index()
        assert self._by_hash is not None
        gt = self._by_hash.get(sha256)
        if gt is None:
            gt = self._by_stem.get(Path(file_name or "").stem.lower())
        return gt

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        if self._latency_ms > 0:
            self._sleep(self._latency_ms / 1000)
        gt = self.lookup(req.sha256, req.file_name)
        if gt is not None:
            data = copy.deepcopy(gt["fields"])
            data["confidence"] = gt_confidence(str(gt["id"]))
        else:
            data = copy.deepcopy(CANNED[int(req.sha256[:8], 16) % len(CANNED)])
        return ExtractionResult(data=data, model=FAKE_MODEL)
