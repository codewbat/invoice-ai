"""GeminiProvider error mapping with a monkeypatched client (no network, no real key)."""

import json
from types import SimpleNamespace

import pytest
from google.genai import errors as genai_errors

from app.core.exceptions import LLMError
from app.llm.base import ExtractionRequest, LLMProvider
from app.llm.gemini import GeminiProvider, _thinking_config
from app.llm.prompts import EXTRACTION_PROMPT
from app.llm.schema import ExtractionOutput

REQ = ExtractionRequest(image_png=b"\x89PNGfake", original_bytes=b"orig", mime_type="image/png",
                        file_name="a.png", sha256="0" * 64)


class FakeModels:
    def __init__(self, outcome):
        self.outcome = outcome
        self.kwargs = None

    def generate_content(self, **kwargs):
        self.kwargs = kwargs
        if isinstance(self.outcome, BaseException):
            raise self.outcome
        return self.outcome


def _provider(outcome, thinking="low"):
    models = FakeModels(outcome)
    client = SimpleNamespace(models=models)
    return GeminiProvider("test-key", "gemini-test", 25, thinking, client=client), models


def _api_error(code: int) -> genai_errors.APIError:
    return genai_errors.APIError(code, {"error": {"code": code, "message": "m", "status": "S"}})


def _resp(text, model_version="gemini-test-001"):
    return SimpleNamespace(text=text, model_version=model_version)


@pytest.mark.parametrize("code,retryable", [
    (408, True), (429, True), (500, True), (502, True), (503, True), (504, True),
    (400, False), (401, False), (403, False), (404, False),
])
def test_api_error_mapping(code, retryable):
    p, _ = _provider(_api_error(code))
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable is retryable
    assert str(code) in str(ei.value) and "test-key" not in str(ei.value)


def test_daily_quota_429_not_retryable():
    body = {"error": {"code": 429, "message": "quota", "status": "RESOURCE_EXHAUSTED",
                      "details": [{"violations": [
                          {"quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}
    p, _ = _provider(genai_errors.ClientError(429, body))
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable is False


def test_client_error_subclass_mapped():
    p, _ = _provider(genai_errors.ClientError(429, {"error": {"code": 429, "message": "q"}}))
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable


@pytest.mark.parametrize("exc", [ConnectionError("reset"), TimeoutError("slow"), RuntimeError("x")])
def test_network_errors_retryable(exc):
    p, _ = _provider(exc)
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable and type(exc).__name__ in str(ei.value)


@pytest.mark.parametrize("text", [None, "", "not json {", "[1, 2]", '"str"', "42"])
def test_bad_output_retryable(text):
    p, _ = _provider(_resp(text))
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable


def test_text_property_raising_is_retryable():
    class Resp:
        @property
        def text(self):
            raise ValueError("no parts")

    p, _ = _provider(Resp())
    with pytest.raises(LLMError) as ei:
        p.extract(REQ)
    assert ei.value.retryable


def test_bad_field_value_passed_through_unchanged():
    payload = {"vendor_name": "A", "total": "abc", "line_items": [], "weird": [1]}
    p, _ = _provider(_resp(json.dumps(payload)))
    r = p.extract(REQ)
    assert r.data == payload and r.model == "gemini-test-001"


def test_model_falls_back_to_configured_id():
    p, _ = _provider(_resp('{"total": 1}', model_version=None))
    assert p.extract(REQ).model == "gemini-test"
    assert p.model_id == "gemini-test" and isinstance(p, LLMProvider)


def test_request_shape():
    p, models = _provider(_resp('{"total": 1}'))
    p.extract(REQ)
    kw = models.kwargs
    assert kw["model"] == "gemini-test"
    part, prompt = kw["contents"]
    assert part.inline_data.data == REQ.image_png and part.inline_data.mime_type == "image/png"
    assert prompt == EXTRACTION_PROMPT  # image before text
    cfg = kw["config"]
    assert cfg.temperature == 0.0 and cfg.response_mime_type == "application/json"
    assert cfg.response_schema is ExtractionOutput and cfg.max_output_tokens == 8192
    assert cfg.thinking_config is not None


def test_thinking_config():
    assert _thinking_config("") is None
    assert str(_thinking_config("low").thinking_level).upper().endswith("LOW")
    p, models = _provider(_resp('{"total": 1}'), thinking="")
    p.extract(REQ)
    assert models.kwargs["config"].thinking_config is None


def test_real_client_constructs_without_network():
    p = GeminiProvider("test-key", "gemini-test", 1.5, "low")
    assert p.model_id == "gemini-test"
