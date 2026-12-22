"""InvoiceRepo: thin data access over SQLModel (backend-design §7.3)."""

from __future__ import annotations

from sqlalchemy.engine import Engine
from sqlmodel import Session, col, select

from app.db.models import InvoiceRow


class InvoiceRepo:
    def __init__(self, engine: Engine):
        self.engine = engine

    def _session(self) -> Session:
        return Session(self.engine, expire_on_commit=False)

    def add(self, row: InvoiceRow) -> InvoiceRow:
        with self._session() as s:
            s.add(row)
            s.commit()
            s.refresh(row)
            return row

    def get(self, id: str) -> InvoiceRow | None:
        with self._session() as s:
            return s.get(InvoiceRow, id)

    def _query(self, status: str | None):
        q = select(InvoiceRow)
        if status is not None:
            q = q.where(InvoiceRow.status == status)
        return q.order_by(col(InvoiceRow.created_at).desc(), col(InvoiceRow.id).desc())

    def list(self, status: str | None, limit: int, offset: int) -> list[InvoiceRow]:
        with self._session() as s:
            return list(s.exec(self._query(status).offset(offset).limit(limit)).all())

    def list_all(self, status: str | None) -> list[InvoiceRow]:
        """Export: no limit, same order as list()."""
        with self._session() as s:
            return list(s.exec(self._query(status)).all())

    def save(self, row: InvoiceRow) -> InvoiceRow:
        with self._session() as s:
            merged = s.merge(row)
            s.commit()
            s.refresh(merged)
            return merged

    def all(self) -> list[InvoiceRow]:
        with self._session() as s:
            return list(s.exec(select(InvoiceRow)).all())
