from fastapi.testclient import TestClient

ORIGIN = "http://localhost:8080"


def test_preflight_from_allowed_origin(client):
    r = client.options("/invoices", headers={"Origin": ORIGIN,
                                             "Access-Control-Request-Method": "POST",
                                             "Access-Control-Request-Headers": "content-type"})
    assert r.status_code == 200
    assert r.headers["access-control-allow-origin"] == ORIGIN
    methods = r.headers["access-control-allow-methods"]
    for m in ("GET", "POST", "PATCH", "OPTIONS"):
        assert m in methods
    assert "access-control-allow-credentials" not in r.headers


def test_preflight_patch(client):
    r = client.options("/invoices/00000000-0000-4000-8000-000000000000",
                       headers={"Origin": ORIGIN, "Access-Control-Request-Method": "PATCH"})
    assert r.status_code == 200


def test_disallowed_origin_gets_no_allow_header(client):
    r = client.get("/health", headers={"Origin": "http://evil.example"})
    assert "access-control-allow-origin" not in r.headers


def test_simple_request_exposes_headers(client):
    r = client.get("/health", headers={"Origin": ORIGIN})
    assert r.headers["access-control-allow-origin"] == ORIGIN
    exposed = {h.strip().lower() for h in r.headers["access-control-expose-headers"].split(",")}
    assert {"location", "content-disposition", "x-invoice-count"} <= exposed


def test_500_envelope_carries_cors_header(app, monkeypatch):
    def boom(*a, **k):
        raise RuntimeError("route failure")

    monkeypatch.setattr(app.state.service.pipeline, "run", boom)
    from tests.conftest import png_bytes
    with TestClient(app, raise_server_exceptions=False) as c:
        r = c.post("/invoices", headers={"Origin": ORIGIN},
                   files={"file": ("x.png", png_bytes(), "image/png")})
    assert r.status_code == 500
    assert r.json()["error"]["code"] == "internal_error"
    assert r.headers["access-control-allow-origin"] == ORIGIN


def test_wildcard_origin_in_demo_mode(settings, fixed_today):
    from app.llm.fake import FakeProvider
    from app.main import create_app

    s = settings.model_copy(update={"cors_origins": "*"})
    app = create_app(s, provider=FakeProvider(s.evals_dir / "data", 0))
    with TestClient(app) as c:
        r = c.get("/health", headers={"Origin": "http://anything.example"})
    assert r.headers["access-control-allow-origin"] == "*"
