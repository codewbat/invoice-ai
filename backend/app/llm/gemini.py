"""GeminiProvider (backend-design §5.8): google-genai, vision input, structured JSON output.

The API key is never logged or put into any error message. App code never imports httpx
(the SDK uses httpx2).
"""

import json

from google import genai
from google.genai import errors as genai_errors
from google.genai import types

from app.core.exceptions import LLMError
from app.llm.base import ExtractionRequest, ExtractionResult
from app.llm.prompts import EXTRACTION_PROMPT
from app.llm.schema import ExtractionOutput

RETRYABLE = {408, 429, 500, 502, 503, 504}
MAX_OUTPUT_TOKENS = 8192  # thinking tokens count against this


def _thinking_config(level: str) -> types.ThinkingConfig | None:
    if not level:
        return None
    try:
        return types.ThinkingConfig(thinking_level=level)  # Gemini 3.x models
    except (ValueError, TypeError):  # older SDK type without the field / unknown level
        return types.ThinkingConfig(thinking_budget=512)


class GeminiProvider:
    def __init__(
        self, api_key: str, model: str, timeout_s: float, thinking_level: str = "low", *,
        client=None,
    ):
        # `client` is injectable for tests (no network); production builds a real client.
        self._client = client or genai.Client(
            api_key=api_key, http_options=types.HttpOptions(timeout=int(timeout_s * 1000))
        )
        self._model = model
        self._thinking = _thinking_config(thinking_level)

    @property
    def model_id(self) -> str:
        return self._model

    def _config(self) -> types.GenerateContentConfig:
        return types.GenerateContentConfig(
            temperature=0.0,
            response_mime_type="application/json",
            response_schema=ExtractionOutput,  # guides the model only
            max_output_tokens=MAX_OUTPUT_TOKENS,
            thinking_config=self._thinking,
        )

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        try:
            resp = self._client.models.generate_content(
                model=self._model,
                contents=[
                    types.Part.from_bytes(data=req.image_png, mime_type="image/png"),
                    EXTRACTION_PROMPT,
                ],
                config=self._config(),
            )
        except genai_errors.APIError as e:
            code = getattr(e, "code", None)
            # A daily free-tier quota won't recover within our retry window: retrying only
            # burns more of it, so fail fast. Per-minute 429s stay retryable.
            daily_quota = code == 429 and "PerDay" in str(e)
            raise LLMError(f"Gemini API error {code}", retryable=code in RETRYABLE and not daily_quota) from e
        except Exception as e:  # network/timeout (httpx2.*, TimeoutError, ConnectionError, ...)
            raise LLMError(f"Gemini call failed: {type(e).__name__}", retryable=True) from e
        try:
            text = resp.text
        except Exception as e:  # SDK may raise when the candidate has no text part
            raise LLMError(f"Gemini response unreadable: {type(e).__name__}", retryable=True) from e
        if not text:
            raise LLMError("Gemini returned an empty response", retryable=True)
        try:
            data = json.loads(text)
        except ValueError as e:
            raise LLMError("Gemini output is not valid JSON", retryable=True) from e
        if not isinstance(data, dict):
            raise LLMError("Gemini output is not a JSON object", retryable=True)
        model_version = getattr(resp, "model_version", None)
        return ExtractionResult(
            data=data,  # raw dict -> normalize_output (§5.4)
            model=model_version if isinstance(model_version, str) and model_version else self._model,
        )
