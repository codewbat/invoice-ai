from app.schemas import Health


def test_health_demo_mode(client):
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json() == {"status": "ok", "version": "1.1.0", "demo_mode": True, "model": "fake"}
    Health.model_validate(r.json())
