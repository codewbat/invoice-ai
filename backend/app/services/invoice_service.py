"""InvoiceService: upload / list / get / patch / approve / export (backend-design §8.3)."""

from __future__ import annotations

import hashlib
import logging
import re
from collections.abc import Callable
from datetime import date
from time import perf_counter
from typing import Any
from uuid import uuid4

from app.core.config import Settings
from app.core.exceptions import CorruptFileError, ExtractionFailedError
from app.core.timeutil import utc_today, utcnow
from app.db.models import InvoiceRow
from app.db.repo import InvoiceRepo
from app.errors import ApiError
from app.graph.normalize import normalize_scalar
from app.schemas import (
    FIELD_KEYS,
    Invoice,
    InvoiceFields,
    InvoicePatch,
    Issue,
)
from app.services.sniff import ALLOWED_MIME, sniff_mime
from app.services.storage import EXT_BY_MIME, FileStore, sanitize_filename
from app.validation.rules import validate_invoice

log = logging.getLogger("app.service")

_ROOT_KEY = re.compile(r"^([A-Za-z_]+)")


def root_key(error_key: str) -> str:
    """'line_items[2].amount' -> 'line_items'; 'total' -> 'total'."""
    m = _ROOT_KEY.match(error_key)
    return m.group(1) if m else error_key


def _plain(v: Any) -> Any:
    return [i.model_dump() for i in v] if isinstance(v, list) else v


def row_to_invoice(row: InvoiceRow) -> Invoice:
    return Invoice(
        id=row.id,
        status=row.status,
        created_at=row.created_at,
        updated_at=row.updated_at,
        approved_at=row.approved_at,
        file_name=row.file_name,
        mime_type=row.mime_type,
        fields=InvoiceFields.model_validate(row.fields),
        field_confidence={k: v for k, v in (row.field_confidence or {}).items()
                          if k in FIELD_KEYS},
        issues=[Issue.model_validate(i) for i in row.issues or []],
        model=row.model,
        latency_ms=row.latency_ms,
    )


def _not_found(id: str) -> ApiError:
    return ApiError(404, "not_found", f"Invoice {id} not found")


class InvoiceService:
    def __init__(self, settings: Settings, repo: InvoiceRepo, store: FileStore, pipeline,
                 today_fn: Callable[[], date] = utc_today):
        self.settings = settings
        self.repo = repo
        self.store = store
        self.pipeline = pipeline
        self.today_fn = today_fn

    def today(self) -> date:
        return self.today_fn()

    # ---- upload ---------------------------------------------------------------------------
    def upload(self, file_name: str | None, data: bytes, content_type: str | None) -> Invoice:
        max_bytes = self.settings.max_upload_bytes
        if len(data) > max_bytes:
            raise ApiError(413, "file_too_large",
                           f"File is larger than the {max_bytes} byte limit",
                           {"max_bytes": max_bytes})
        if len(data) == 0:
            raise ApiError(400, "empty_file", "The uploaded file is empty")
        mime = sniff_mime(data)
        if mime is None:
            received = content_type or "unknown"
            raise ApiError(
                415, "unsupported_file_type",
                f"File type {received} is not supported. Upload a PNG, JPEG, WebP image or a PDF.",
                {"received": received, "allowed": list(ALLOWED_MIME)},
            )
        safe_name = sanitize_filename(file_name, EXT_BY_MIME[mime])

        t0 = perf_counter()
        try:
            result = self.pipeline.run(file_bytes=data, mime_type=mime, file_name=safe_name)
        except CorruptFileError as e:
            raise ApiError(400, "corrupt_file",
                           "The file could not be read as an image or PDF") from e
        except ExtractionFailedError as e:
            log.warning("extraction_failed attempts=%d reason=%s", e.attempts, str(e))
            raise ApiError(
                502, "extraction_failed",
                f"The AI model could not extract this invoice after {e.attempts} attempt(s)",
                {"attempts": e.attempts, "reason": str(e)},
            ) from e
        latency_ms = int((perf_counter() - t0) * 1000)

        id = str(uuid4())
        now = utcnow()
        rel = self.store.save(id, mime, data, now)
        row = InvoiceRow(
            id=id, status=result.status, created_at=now, updated_at=now, approved_at=None,
            file_name=safe_name, mime_type=mime, file_path=rel, file_size=len(data),
            file_sha256=hashlib.sha256(data).hexdigest(),
            fields=result.fields.model_dump(mode="json"),
            field_confidence=dict(result.field_confidence),
            issues=[i.model_dump(mode="json") for i in result.issues],
            extraction_errors=list(result.extraction_errors),
            model=result.model, latency_ms=latency_ms,
        )
        row = self.repo.add(row)
        log.info(
            "pipeline_done invoice_id=%s model=%s attempts=%d status=%s issue_codes=%s "
            "latency_ms=%d",
            id, result.model, result.attempts, result.status,
            [i.code for i in result.issues], latency_ms,
        )
        return row_to_invoice(row)

    # ---- read -----------------------------------------------------------------------------
    def list(self, status: str | None, limit: int, offset: int) -> list[Invoice]:
        return [row_to_invoice(r) for r in self.repo.list(status, limit, offset)]

    def _row(self, id: str) -> InvoiceRow:
        row = self.repo.get(id)
        if row is None:
            raise _not_found(id)
        return row

    def get(self, id: str) -> Invoice:
        return row_to_invoice(self._row(id))

    def file_path(self, id: str):
        row = self._row(id)
        path = self.store.path_for(row.file_path)
        if path is None or not path.is_file():
            raise ApiError(404, "file_missing", f"The stored file for invoice {id} is missing")
        return row, path

    def export_rows(self, status: str | None) -> list[Invoice]:
        return [row_to_invoice(r) for r in self.repo.list_all(status)]

    # ---- write ----------------------------------------------------------------------------
    @staticmethod
    def _ensure_editable(row: InvoiceRow, message: str) -> None:
        if row.status == "approved":
            raise ApiError(409, "invalid_state", message, {"status": "approved"})

    def patch(self, id: str, body: InvoicePatch) -> Invoice:
        row = self._row(id)
        self._ensure_editable(row, "Invoice is approved and can no longer be edited")
        patch = body.fields
        keys = set(patch.model_fields_set)
        updates = {k: normalize_scalar(k, getattr(patch, k)) for k in keys}
        current = InvoiceFields.model_validate(row.fields)
        merged = InvoiceFields.model_validate(
            {**current.model_dump(), **{k: _plain(v) for k, v in updates.items()}}
        )
        confidence = {**(row.field_confidence or {}), **{k: 1.0 for k in keys}}
        extraction_errors = [e for e in row.extraction_errors or [] if root_key(e) not in keys]
        issues = validate_invoice(merged, confidence, extraction_errors, today=self.today_fn(),
                                  threshold=self.settings.confidence_threshold)
        row.fields = merged.model_dump(mode="json")
        row.field_confidence = confidence
        row.extraction_errors = extraction_errors
        row.issues = [i.model_dump(mode="json") for i in issues]
        row.status = "needs_review" if issues else row.status
        row.updated_at = utcnow()
        return row_to_invoice(self.repo.save(row))

    def approve(self, id: str) -> Invoice:
        row = self._row(id)
        self._ensure_editable(row, "Invoice is already approved")
        now = utcnow()
        row.status = "approved"
        row.approved_at = now
        row.updated_at = now
        return row_to_invoice(self.repo.save(row))
