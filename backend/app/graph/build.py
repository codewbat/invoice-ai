"""LangGraph pipeline (backend-design §4.9, §5): prepare -> extract (retry) -> validate -> route."""

import hashlib
import time
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date
from functools import partial
from typing import Literal

from langgraph.graph import END, START, StateGraph

from app.core.config import Settings
from app.core.exceptions import ExtractionFailedError
from app.core.timeutil import utc_today
from app.graph.nodes.extract import after_extract, extract_node
from app.graph.nodes.prepare import prepare_node
from app.graph.nodes.route import route_node
from app.graph.nodes.validate import validate_node
from app.graph.state import InvoiceState
from app.llm.base import LLMProvider
from app.schemas import InvoiceFields, Issue

RECURSION_LIMIT = 25


@dataclass(frozen=True)
class PipelineResult:
    fields: InvoiceFields
    field_confidence: dict[str, float]
    extraction_errors: list[str]
    issues: list[Issue]
    status: Literal["auto_approved", "needs_review"]
    model: str
    attempts: int


def build_graph(
    provider: LLMProvider,
    settings: Settings,
    today_fn: Callable[[], date] = utc_today,
    sleep_fn: Callable[[float], None] = time.sleep,
):
    g = StateGraph(InvoiceState)
    g.add_node("prepare", partial(prepare_node, settings=settings))
    g.add_node(
        "extract", partial(extract_node, provider=provider, settings=settings, sleep_fn=sleep_fn)
    )
    g.add_node("validate", partial(validate_node, settings=settings, today_fn=today_fn))
    g.add_node("route", route_node)
    g.add_edge(START, "prepare")
    g.add_edge("prepare", "extract")
    g.add_conditional_edges(
        "extract",
        partial(after_extract, max_attempts=settings.llm_max_attempts),
        {"validate": "validate", "retry": "extract", "fail": END},
    )
    g.add_edge("validate", "route")
    g.add_edge("route", END)
    return g.compile()


class InvoicePipeline:
    def __init__(
        self,
        provider: LLMProvider,
        settings: Settings,
        today_fn: Callable[[], date] = utc_today,
        sleep_fn: Callable[[float], None] = time.sleep,
    ):
        self.provider = provider
        self.settings = settings
        self._graph = build_graph(provider, settings, today_fn, sleep_fn)

    def run(self, *, file_bytes: bytes, mime_type: str, file_name: str) -> PipelineResult:
        """Raises CorruptFileError (->400) or ExtractionFailedError (->502)."""
        state: InvoiceState = {
            "file_bytes": file_bytes,
            "mime_type": mime_type,
            "file_name": file_name,
            "sha256": hashlib.sha256(file_bytes).hexdigest(),
            "attempts": 0,
        }
        final = self._graph.invoke(state, config={"recursion_limit": RECURSION_LIMIT})
        if final.get("fields") is None:
            raise ExtractionFailedError(final.get("error") or "unknown", final.get("attempts", 0))
        return PipelineResult(
            fields=final["fields"],
            field_confidence=dict(final.get("field_confidence", {})),
            extraction_errors=list(final.get("extraction_errors", [])),
            issues=list(final.get("issues", [])),
            status=final["status"],
            model=final.get("model") or self.provider.model_id,
            attempts=final["attempts"],
        )
