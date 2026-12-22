"""Structured output schema passed to Gemini as response_schema (backend-design §5.6).

Money is float here (Gemini schemas have no decimal); conversion to Decimal happens in the
normaliser. This model only guides the model: provider output is NOT validated against it.
"""

from pydantic import BaseModel, Field


class LineItemOut(BaseModel):
    description: str | None
    quantity: float | None
    unit_price: float | None
    amount: float | None


class ConfidenceOut(BaseModel):
    vendor_name: float
    vendor_gstin: float
    invoice_number: float
    invoice_date: float
    currency: float
    line_items: float
    subtotal: float
    tax_total: float
    total: float


class ExtractionOutput(BaseModel):
    vendor_name: str | None
    vendor_gstin: str | None
    invoice_number: str | None
    invoice_date: str | None = Field(description="yyyy-mm-dd")
    currency: str | None = Field(description="ISO 4217, e.g. INR")
    line_items: list[LineItemOut]
    subtotal: float | None
    tax_total: float | None
    total: float | None
    confidence: ConfidenceOut
