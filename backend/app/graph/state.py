"""LangGraph state (backend-design §4.8). Frozen interface."""

from typing import Any, Literal, TypedDict

from app.schemas import InvoiceFields, Issue


class InvoiceState(TypedDict, total=False):
    # inputs (set by InvoicePipeline.run)
    file_bytes: bytes
    mime_type: str
    file_name: str
    sha256: str
    # prepare
    image_png: bytes
    # extract
    attempts: int  # number of extract calls made so far
    raw_output: dict[str, Any] | None
    model: str
    error: str | None  # last LLM error message
    error_retryable: bool
    fields: InvoiceFields | None  # normalised
    field_confidence: dict[str, float]
    extraction_errors: list[str]  # field keys the model returned unusable values for
    # validate
    issues: list[Issue]
    # route
    status: Literal["auto_approved", "needs_review"]
