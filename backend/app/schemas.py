"""Pydantic models mirroring contract/openapi.yaml v1.1.0 components/schemas, same names
(backend-design §4.6). Frozen interface: change only via the contract keeper."""

from datetime import datetime
from decimal import Decimal
from typing import Annotated, Any, Literal

from pydantic import (
    AfterValidator,
    BaseModel,
    ConfigDict,
    Field,
    PlainSerializer,
    model_validator,
)

from app.core.money import q2, q3
from app.core.timeutil import to_iso_z

Money = Annotated[
    Decimal, AfterValidator(q2), PlainSerializer(float, return_type=float, when_used="json")
]
NullableMoney = Annotated[
    Decimal | None,
    AfterValidator(q2),
    PlainSerializer(
        lambda d: None if d is None else float(d), return_type=float | None, when_used="json"
    ),
]
Quantity = Annotated[
    Decimal | None,
    AfterValidator(q3),
    PlainSerializer(
        lambda d: None if d is None else float(d), return_type=float | None, when_used="json"
    ),
]
UtcDateTime = Annotated[datetime, PlainSerializer(to_iso_z, return_type=str, when_used="json")]
NullableUtcDateTime = Annotated[
    datetime | None, PlainSerializer(to_iso_z, return_type=str | None, when_used="json")
]

InvoiceStatus = Literal["auto_approved", "needs_review", "approved"]
MimeType = Literal["image/png", "image/jpeg", "image/webp", "application/pdf"]
FieldKey = Literal[
    "vendor_name",
    "vendor_gstin",
    "invoice_number",
    "invoice_date",
    "currency",
    "line_items",
    "subtotal",
    "tax_total",
    "total",
]
IssueCode = Literal[
    "missing_field",
    "subtotal_mismatch",
    "total_mismatch",
    "line_amount_mismatch",
    "invalid_gstin",
    "invalid_date",
    "future_date",
    "invalid_currency",
    "low_confidence",
    "extraction_failed",
]
ErrorCode = Literal[
    "missing_file",
    "empty_file",
    "corrupt_file",
    "file_too_large",
    "unsupported_file_type",
    "extraction_failed",
    "not_found",
    "file_missing",
    "invalid_state",
    "validation_error",
    "internal_error",
]
FIELD_KEYS: tuple[str, ...] = FieldKey.__args__
SCALAR_KEYS = tuple(k for k in FIELD_KEYS if k != "line_items")


class _Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Issue(_Strict):
    field: str | None
    code: IssueCode
    message: str = Field(min_length=1)


class LineItem(_Strict):
    description: str | None = Field(default=None, max_length=500)
    quantity: Quantity = None
    unit_price: NullableMoney = None
    amount: NullableMoney = None


class InvoiceFields(_Strict):
    vendor_name: str | None = Field(default=None, max_length=300)
    vendor_gstin: str | None = Field(default=None, max_length=30)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = Field(default=None, max_length=40)
    currency: str | None = Field(default=None, max_length=10)
    line_items: list[LineItem] = Field(default_factory=list)
    subtotal: NullableMoney = None
    tax_total: NullableMoney = None
    total: NullableMoney = None


class InvoiceFieldsPatch(_Strict):
    vendor_name: str | None = Field(default=None, max_length=300)
    vendor_gstin: str | None = Field(default=None, max_length=30)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = Field(default=None, max_length=40)
    currency: str | None = Field(default=None, max_length=10)
    line_items: list[LineItem] | None = None  # explicit null -> 422 (contract: array only)
    subtotal: NullableMoney = None
    tax_total: NullableMoney = None
    total: NullableMoney = None

    @model_validator(mode="after")
    def _non_empty(self):
        if not self.model_fields_set:
            raise ValueError("fields must contain at least one key")
        if "line_items" in self.model_fields_set and self.line_items is None:
            raise ValueError("line_items must be an array, not null")
        return self


class InvoicePatch(_Strict):
    fields: InvoiceFieldsPatch


class Invoice(_Strict):
    id: str
    status: InvoiceStatus
    created_at: UtcDateTime
    updated_at: UtcDateTime
    approved_at: NullableUtcDateTime
    file_name: str
    mime_type: MimeType
    fields: InvoiceFields
    field_confidence: dict[FieldKey, Annotated[float, Field(ge=0, le=1)]]
    issues: list[Issue]
    model: str
    latency_ms: int = Field(ge=0)


class StatusCounts(_Strict):
    auto_approved: int = 0
    needs_review: int = 0
    approved: int = 0


class CurrencyTotal(_Strict):
    currency: str
    total: Money
    invoice_count: int


class EvalSummary(_Strict):
    run_at: UtcDateTime
    model: str
    invoice_count: int
    field_accuracy: float = Field(ge=0, le=1)
    line_item_f1: float = Field(ge=0, le=1)
    routing_accuracy: float = Field(ge=0, le=1)


class Stats(_Strict):
    invoice_count: int
    by_status: StatusCounts
    totals_by_currency: list[CurrencyTotal]
    avg_latency_ms: float | None
    latest_eval: EvalSummary | None


class Health(_Strict):
    status: Literal["ok"] = "ok"
    version: str
    demo_mode: bool
    model: str


class ErrorBody(_Strict):
    code: ErrorCode
    message: str = Field(min_length=1)
    details: dict[str, Any] | None = None


class Error(_Strict):
    error: ErrorBody
