"""validate node: deterministic business rules (B3's validate_invoice)."""

from collections.abc import Callable
from datetime import date

from app.core.config import Settings
from app.graph.state import InvoiceState
from app.validation.rules import validate_invoice


def validate_node(state: InvoiceState, *, settings: Settings, today_fn: Callable[[], date]) -> dict:
    issues = validate_invoice(
        state["fields"],
        state.get("field_confidence", {}),
        state.get("extraction_errors", []),
        today=today_fn(),
        threshold=settings.confidence_threshold,
    )
    return {"issues": issues}
