"""extract node + after_extract conditional edge (backend-design §5.1, §5.2)."""

from collections.abc import Callable
from typing import Literal

from app.core.config import Settings
from app.core.exceptions import LLMError
from app.graph.normalize import OutputSchemaError, normalize_output
from app.graph.state import InvoiceState
from app.llm.base import ExtractionRequest, LLMProvider


def extract_node(
    state: InvoiceState,
    *,
    provider: LLMProvider,
    settings: Settings,
    sleep_fn: Callable[[float], None],
) -> dict:
    n = state.get("attempts", 0)
    if n > 0:
        sleep_fn(settings.llm_backoff_base_s * 2 ** (n - 1))
    req = ExtractionRequest(
        image_png=state["image_png"],
        original_bytes=state["file_bytes"],
        mime_type=state["mime_type"],
        file_name=state["file_name"],
        sha256=state["sha256"],
    )
    try:
        result = provider.extract(req)
    except LLMError as e:
        return {
            "attempts": n + 1,
            "raw_output": None,
            "error": str(e),
            "error_retryable": e.retryable,
            "fields": None,
        }
    try:
        fields, confidence, extraction_errors = normalize_output(result.data)
    except OutputSchemaError as e:
        return {
            "attempts": n + 1,
            "raw_output": result.data if isinstance(result.data, dict) else None,
            "model": result.model,
            "error": str(e),
            "error_retryable": True,
            "fields": None,
        }
    return {
        "attempts": n + 1,
        "raw_output": result.data,
        "model": result.model,
        "error": None,
        "error_retryable": False,
        "fields": fields,
        "field_confidence": confidence,
        "extraction_errors": extraction_errors,
    }


def after_extract(state: InvoiceState, *, max_attempts: int) -> Literal["validate", "retry", "fail"]:
    if state.get("fields") is not None:
        return "validate"
    if state.get("error_retryable") and state.get("attempts", 0) < max_attempts:
        return "retry"
    return "fail"
