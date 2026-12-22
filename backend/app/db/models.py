"""SQLModel table for invoices (backend-design §7.1).

Timestamps are naive UTC. sqlmodel 0.0.51 maps plain `datetime` to a tz-aware column that
rejects naive values, so the fields are annotated `NaiveDatetime` (DateTime(timezone=False)).
"""

from pydantic import NaiveDatetime
from sqlalchemy import JSON, Column, Index
from sqlmodel import Field, SQLModel


class InvoiceRow(SQLModel, table=True):
    __tablename__ = "invoice"
    __table_args__ = (Index("ix_invoice_status_created", "status", "created_at"),)

    id: str = Field(primary_key=True, max_length=36)  # uuid4 str
    status: str = Field(index=True, max_length=20)
    created_at: NaiveDatetime = Field(index=True)  # naive UTC
    updated_at: NaiveDatetime
    approved_at: NaiveDatetime | None = None
    file_name: str = Field(max_length=255)
    mime_type: str = Field(max_length=40)
    file_path: str = Field(max_length=255)  # relative to UPLOAD_DIR, posix
    file_size: int
    file_sha256: str = Field(index=True, max_length=64)
    # JSON columns: always reassign new objects, never mutate in place.
    fields: dict = Field(sa_column=Column(JSON, nullable=False))
    field_confidence: dict = Field(sa_column=Column(JSON, nullable=False))
    issues: list = Field(sa_column=Column(JSON, nullable=False))
    extraction_errors: list = Field(sa_column=Column(JSON, nullable=False))
    model: str = Field(max_length=100)
    latency_ms: int
