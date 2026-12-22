import json
from datetime import datetime
from decimal import Decimal

from app.db.models import InvoiceRow
from app.services.stats_service import compute_stats, load_latest_eval

T = datetime(2026, 12, 22, 10, 0, 0)
EVAL = {"run_at": "2026-12-22T08:00:00Z", "model": "gemini-3.8-flash", "provider": "gemini",
        "invoice_count": 20, "field_accuracy": 0.93, "line_item_f1": 0.89,
        "routing_accuracy": 0.95, "per_invoice": []}


def _row(i, status, currency, total, latency=100):
    return InvoiceRow(
        id=f"id{i}", status=status, created_at=T, updated_at=T, file_name="a.png",
        mime_type="image/png", file_path="2026/12/a.png", file_size=1, file_sha256="0" * 64,
        fields={"currency": currency, "total": total, "line_items": []}, field_confidence={},
        issues=[], extraction_errors=[], model="fake", latency_ms=latency,
    )


def test_grouping_unknown_currency_and_sort(tmp_path):
    rows = [
        _row(1, "auto_approved", "INR", 100.10, 100),
        _row(2, "needs_review", "INR", 200.205, 200),
        _row(3, "approved", "USD", 1000.0, 300),
        _row(4, "approved", None, 50.0, 400),
        _row(5, "needs_review", "EUR", None, 500),  # null total: not grouped
        _row(6, "auto_approved", "GBP", 1000.0, 600),
    ]
    s = compute_stats(rows, tmp_path)
    assert s.invoice_count == 6
    assert s.by_status.model_dump() == {"auto_approved": 2, "needs_review": 2, "approved": 2}
    got = [(c.currency, c.total, c.invoice_count) for c in s.totals_by_currency]
    assert got == [
        ("GBP", Decimal("1000.00"), 1),
        ("USD", Decimal("1000.00"), 1),
        ("INR", Decimal("300.31"), 2),
        ("UNKNOWN", Decimal("50.00"), 1),
    ]
    assert s.avg_latency_ms == 350.0
    assert s.latest_eval is None


def test_empty(tmp_path):
    s = compute_stats([], tmp_path)
    assert s.invoice_count == 0
    assert s.by_status.model_dump() == {"auto_approved": 0, "needs_review": 0, "approved": 0}
    assert s.totals_by_currency == []
    assert s.avg_latency_ms is None


def test_avg_latency_rounded_to_one_dp(tmp_path):
    s = compute_stats([_row(1, "approved", "INR", 1, 1), _row(2, "approved", "INR", 1, 2),
                       _row(3, "approved", "INR", 1, 2)], tmp_path)
    assert s.avg_latency_ms == 1.7


def test_latest_eval_missing(tmp_path):
    assert load_latest_eval(tmp_path) is None


def test_latest_eval_valid_ignores_extra_keys(tmp_path):
    (tmp_path / "results.json").write_text(json.dumps(EVAL), encoding="utf-8")
    ev = load_latest_eval(tmp_path)
    assert ev is not None
    assert ev.model == "gemini-3.8-flash" and ev.invoice_count == 20
    assert ev.model_dump(mode="json")["run_at"] == "2026-12-22T08:00:00Z"
    assert compute_stats([], tmp_path).latest_eval == ev


def test_latest_eval_invalid(tmp_path):
    p = tmp_path / "results.json"
    p.write_text("{not json", encoding="utf-8")
    assert load_latest_eval(tmp_path) is None
    p.write_text(json.dumps({**EVAL, "field_accuracy": 1.5}), encoding="utf-8")
    assert load_latest_eval(tmp_path) is None
    p.write_text(json.dumps({k: v for k, v in EVAL.items() if k != "model"}), encoding="utf-8")
    assert load_latest_eval(tmp_path) is None
    p.write_text("[1, 2]", encoding="utf-8")
    assert load_latest_eval(tmp_path) is None


def test_fake_results_are_never_read(tmp_path):
    (tmp_path / "results.fake.json").write_text(json.dumps(EVAL), encoding="utf-8")
    assert load_latest_eval(tmp_path) is None
