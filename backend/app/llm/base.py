"""LLM provider interface (backend-design §4.7). Frozen interface."""

from dataclasses import dataclass
from typing import Any, Protocol, runtime_checkable


@dataclass(frozen=True)
class ExtractionRequest:
    image_png: bytes  # prepared page image (always PNG)
    original_bytes: bytes  # uploaded bytes (FakeProvider hashes these)
    mime_type: str  # original mime
    file_name: str
    sha256: str  # hex digest of original_bytes


@dataclass(frozen=True)
class ExtractionResult:
    data: dict[str, Any]  # JSON object shaped like llm/schema.py ExtractionOutput
    model: str  # model id actually used ("fake" for FakeProvider)


@runtime_checkable
class LLMProvider(Protocol):
    @property
    def model_id(self) -> str:  # configured id, shown by /health
        ...

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        """Raises app.core.exceptions.LLMError(retryable=...)."""
        ...
