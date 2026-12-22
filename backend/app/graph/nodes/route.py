"""route node: issues -> status."""

from app.graph.state import InvoiceState
from app.validation.rules import route_status


def route_node(state: InvoiceState) -> dict:
    return {"status": route_status(state.get("issues", []))}
