import json

from app.schemas import Stats


def test_stats_empty(client):
    r = client.get("/stats")
    assert r.status_code == 200
    assert r.json() == {"invoice_count": 0,
                        "by_status": {"auto_approved": 0, "needs_review": 0, "approved": 0},
                        "totals_by_currency": [], "avg_latency_ms": None, "latest_eval": None}


def test_stats_after_uploads(client, upload):
    upload("good")
    bad = upload("bad").json()
    upload("usd")
    client.post(f"/invoices/{bad['id']}/approve")
    body = client.get("/stats").json()
    Stats.model_validate(body)
    assert body["invoice_count"] == 3
    assert body["by_status"] == {"auto_approved": 2, "needs_review": 0, "approved": 1}
    assert body["totals_by_currency"] == [
        {"currency": "INR", "total": 18200.0, "invoice_count": 2},
        {"currency": "USD", "total": 120.0, "invoice_count": 1},
    ]
    assert isinstance(body["avg_latency_ms"], float)


def test_stats_reads_results_json_only(client, settings):
    ev = {"run_at": "2026-12-22T08:00:00Z", "model": "gemini-3.8-flash", "invoice_count": 20,
          "field_accuracy": 0.5, "line_item_f1": 0.5, "routing_accuracy": 0.5}
    (settings.evals_dir / "results.fake.json").write_text(json.dumps(ev), encoding="utf-8")
    assert client.get("/stats").json()["latest_eval"] is None
    (settings.evals_dir / "results.json").write_text(json.dumps(ev), encoding="utf-8")
    assert client.get("/stats").json()["latest_eval"] == ev
