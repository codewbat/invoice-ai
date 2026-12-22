from app.core.exceptions import ExtractionFailedError, LLMError
from app.llm.base import ExtractionRequest, ExtractionResult
from app.main import create_app
from app.schemas import Error
from tests.conftest import png_bytes


class AlwaysFailProvider:
    def __init__(self, retryable: bool):
        self.retryable = retryable
        self.calls = 0

    @property
    def model_id(self) -> str:
        return "always-fail"

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        self.calls += 1
        raise LLMError("provider down", retryable=self.retryable)


def _client(settings, provider):
    from fastapi.testclient import TestClient
    return TestClient(create_app(settings, provider=provider))


def test_502_after_retries_and_nothing_stored(settings):
    provider = AlwaysFailProvider(retryable=True)
    with _client(settings, provider) as c:
        r = c.post("/invoices", files={"file": ("x.png", png_bytes(), "image/png")})
        assert r.status_code == 502
        err = Error.model_validate(r.json()).error
        assert err.code == "extraction_failed"
        assert err.details["attempts"] == settings.llm_max_attempts == provider.calls
        assert err.message == (f"The AI model could not extract this invoice after "
                               f"{settings.llm_max_attempts} attempt(s)")
        assert isinstance(err.details["reason"], str) and err.details["reason"]
        assert c.get("/invoices").json() == []
        assert not [p for p in settings.upload_dir.rglob("*") if p.is_file()]


def test_502_non_retryable_single_attempt(settings):
    provider = AlwaysFailProvider(retryable=False)
    with _client(settings, provider) as c:
        r = c.post("/invoices", files={"file": ("x.png", png_bytes(), "image/png")})
        assert r.status_code == 502
        assert r.json()["error"]["details"]["attempts"] == 1 == provider.calls


def test_extraction_failed_error_mapping(client, app, monkeypatch):
    def boom(**_):
        raise ExtractionFailedError("bad json", 2)

    monkeypatch.setattr(app.state.service.pipeline, "run", boom)
    r = client.post("/invoices", files={"file": ("x.png", png_bytes(), "image/png")})
    assert r.status_code == 502
    assert r.json()["error"]["details"] == {"attempts": 2, "reason": "bad json"}


def test_unknown_route_404(client):
    r = client.get("/nope")
    assert r.status_code == 404
    assert r.json() == {"error": {"code": "not_found", "message": "Not found",
                                  "details": {"path": "/nope"}}}


def test_method_not_allowed_405(client):
    r = client.delete("/invoices")
    assert r.status_code == 405
    body = Error.model_validate(r.json())
    assert body.error.code == "validation_error"
    assert body.error.details == {"method": "DELETE"}


def test_unhandled_exception_500_envelope(app, monkeypatch):
    from fastapi.testclient import TestClient

    def boom(*a, **k):
        raise RuntimeError("secret internals")

    monkeypatch.setattr(app.state.service, "list", boom)
    with TestClient(app, raise_server_exceptions=False) as c:
        r = c.get("/invoices")
    assert r.status_code == 500
    assert r.json() == {"error": {"code": "internal_error", "message": "Internal server error",
                                  "details": None}}
    assert "secret" not in r.text
