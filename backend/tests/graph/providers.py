"""In-test LLM providers for pipeline tests (B2)."""

import copy
from typing import Any

from app.core.exceptions import LLMError
from app.llm.base import ExtractionRequest, ExtractionResult
from app.llm.fake import CANNED


class StaticProvider:
    """Always returns the same data (default: canned invoice #1, auto_approved)."""

    def __init__(self, data: dict[str, Any] | None = None, model: str = "static"):
        self.data = data if data is not None else copy.deepcopy(CANNED[1])
        self.model = model
        self.calls: list[ExtractionRequest] = []

    @property
    def model_id(self) -> str:
        return self.model

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        self.calls.append(req)
        return ExtractionResult(data=copy.deepcopy(self.data), model=self.model)


class FlakyProvider(StaticProvider):
    """Raises a retryable LLMError `failures` times, then succeeds."""

    def __init__(self, failures: int = 2, **kw):
        super().__init__(**kw)
        self.failures = failures

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        self.calls.append(req)
        if len(self.calls) <= self.failures:
            raise LLMError(f"transient failure #{len(self.calls)}", retryable=True)
        return ExtractionResult(data=copy.deepcopy(self.data), model=self.model)


class AlwaysFailProvider:
    def __init__(self, retryable: bool = True, message: str = "model unavailable"):
        self.retryable = retryable
        self.message = message
        self.calls = 0

    @property
    def model_id(self) -> str:
        return "always-fail"

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        self.calls += 1
        raise LLMError(self.message, retryable=self.retryable)


class GarbageProvider(StaticProvider):
    """Returns output with no recognisable keys `garbage` times, then valid data."""

    def __init__(self, garbage: int = 1, **kw):
        super().__init__(**kw)
        self.garbage = garbage

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        self.calls.append(req)
        if len(self.calls) <= self.garbage:
            return ExtractionResult(data={"foo": "bar"}, model=self.model)
        return ExtractionResult(data=copy.deepcopy(self.data), model=self.model)
