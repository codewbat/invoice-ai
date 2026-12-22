"""evals/metrics.py + run_evals report helpers (backend-design §9.3, §9.4)."""

import json
from pathlib import Path

import metrics
import pytest
import run_evals
from metrics import field_match, match_line_items, norm_id, norm_text, prf

EVALS_DIR = Path(__file__).resolve().parents[3] / "evals"


def test_norm_text():
    assert norm_text("  Sharma Traders Pvt. Ltd ") == "sharmatraderspvtltd"
    assert norm_text("") is None
    assert norm_text("--") is None
    assert norm_text(None) is None


def test_norm_id():
    assert norm_id("st/2026 - 1042") == "ST20261042"
    assert norm_id("") is None
    assert norm_id(None) is None


@pytest.mark.parametrize(("key", "pred", "truth", "exact", "norm"), [
    ("total", 100.004, 100.0, True, True),
    ("total", 100.02, 100.0, False, False),
    ("total", None, None, True, True),
    ("tax_total", None, 0.0, False, False),
    ("subtotal", "abc", 1.0, False, False),
    ("vendor_name", "SHARMA TRADERS PVT. LTD", "Sharma Traders Pvt Ltd", False, True),
    ("vendor_gstin", "27aapfu0939f1zv", "27AAPFU0939F1ZV", False, True),
    ("invoice_number", "ST 2026 1042", "ST/2026/1042", False, True),
    ("invoice_date", " 2026-03-05 ", "2026-03-05", False, True),
    ("currency", "inr", "INR", False, True),
    ("currency", "INR", "INR", True, True),
    ("vendor_gstin", None, "27AAPFU0939F1ZV", False, False),
    ("vendor_gstin", "27AAPFU0939F1ZV", None, False, False),
    ("vendor_gstin", None, None, True, True),
])
def test_field_match(key, pred, truth, exact, norm):
    assert field_match(key, pred, truth, normalized=False) is exact
    assert field_match(key, pred, truth, normalized=True) is norm


def test_match_line_items_greedy():
    truth = [{"description": "Office chair", "amount": 1200.0},
             {"description": "Desk lamp", "amount": 800.0},
             {"description": "Desk lamp", "amount": 800.0}]
    pred = [{"description": "Desk Lamp", "amount": 800.0},
            {"description": "office chair.", "amount": 1200.0},
            {"description": "Something else", "amount": 800.0},
            {"description": "Desk lamp", "amount": 801.0}]
    assert match_line_items(pred, truth) == (2, 4, 3)
    assert match_line_items([], []) == (0, 0, 0)
    assert match_line_items([], truth) == (0, 0, 3)


def test_prf():
    assert prf(0, 0, 0) == (1.0, 1.0, 1.0)
    assert prf(0, 0, 3) == (0.0, 0.0, 0.0)
    p, r, f = prf(2, 4, 3)
    assert (p, r) == (0.5, 2 / 3)
    assert f == pytest.approx(2 * 0.5 * (2 / 3) / (0.5 + 2 / 3))


def test_percentile_and_routing():
    assert metrics.percentile([], 50) is None
    assert metrics.percentile([10, 20, 30, 40], 50) == 25
    assert metrics.percentile([5], 95) == 5
    r = metrics.routing_metrics([("needs_review", "needs_review"), ("auto_approved",
                                 "needs_review"), ("needs_review", "auto_approved"),
                                 ("auto_approved", "auto_approved")])
    assert r["confusion"] == {"tp": 1, "fp": 1, "fn": 1, "tn": 1}
    assert (r["precision"], r["recall"], r["accuracy"]) == (0.5, 0.5, 0.5)


# ---------- run_evals pure helpers ----------

GT = {"id": "x1", "file": "x1.png", "expected_status": "needs_review",
      "fields": {"vendor_name": "Acme", "vendor_gstin": None, "invoice_number": "A-1",
                 "invoice_date": "2026-01-02", "currency": "INR",
                 "line_items": [{"description": "Pen", "quantity": 1, "unit_price": 10.0,
                                 "amount": 10.0}],
                 "subtotal": 10.0, "tax_total": None, "total": 10.0}}


def test_output_suffix_honesty_rules(tmp_path):
    default = tmp_path / "data"
    assert run_evals.output_suffix("fake", limit=None, data_dir=default,
                                   default_data=default) == ".fake"
    assert run_evals.output_suffix("fake", limit=3, data_dir=tmp_path,
                                   default_data=default) == ".fake"
    assert run_evals.output_suffix("gemini", limit=5, data_dir=default,
                                   default_data=default) == ".partial"
    assert run_evals.output_suffix("gemini", limit=None, data_dir=tmp_path / "other",
                                   default_data=default) == ".partial"
    assert run_evals.output_suffix("gemini", limit=None, data_dir=default,
                                   default_data=default) == ""
    # any extraction failure on a full real run must not reach results.json (the dashboard)
    assert run_evals.output_suffix("gemini", limit=None, data_dir=default,
                                   default_data=default, failures=1) == ".incomplete"
    assert run_evals.output_suffix("fake", limit=None, data_dir=default,
                                   default_data=default, failures=3) == ".fake"


def test_score_and_report_success_and_failure():
    pred = json.loads(json.dumps(GT["fields"]))
    pred["vendor_name"] = "ACME"
    pred["total"] = 11.0
    ok = run_evals.score_invoice(GT, pred, "auto_approved", [], 100)
    assert ok["field_correct"] == {"vendor_name": True, "invoice_number": True,
                                   "invoice_date": True, "currency": True,
                                   "subtotal": True, "total": False}
    assert ok["_exact"]["vendor_name"] is False
    assert (ok["line_tp"], ok["n_pred"], ok["n_truth"]) == (1, 1, 1)
    bad = run_evals.score_invoice(GT, None, None, [], 300)
    assert bad["status"] == "needs_review"
    assert not any(bad["field_correct"].values())
    assert (bad["line_tp"], bad["n_pred"], bad["n_truth"]) == (0, 0, 1)

    rep = run_evals.build_report([ok, bad], provider="gemini", model="m", run_at="t",
                                 dataset_sha="abc", commit="unknown")
    assert rep["invoice_count"] == 2 and rep["failures"] == 1
    assert rep["field_accuracy"] == round(5 / 12, 4)
    assert rep["field_accuracy_all"] == round(7 / 16, 4)  # vendor_gstin/tax null==null once
    assert rep["line_item_f1"] == round(prf(1, 1, 2)[2], 4)
    assert rep["routing_accuracy"] == 0.5
    assert rep["routing"]["confusion"] == {"tp": 1, "fp": 0, "fn": 1, "tn": 0}
    assert rep["per_field"]["vendor_gstin"]["non_null"] == {"exact": None, "normalized": None,
                                                            "n": 0}
    assert rep["per_field"]["vendor_gstin"]["all"]["n"] == 2
    assert rep["latency_ms"] == {"mean": 200.0, "p50": 200.0, "p95": 290.0}
    assert all(not k.startswith("_") and k != "failed"
               for inv in rep["per_invoice"] for k in inv)
    md = run_evals.render_markdown(rep, ".fake")
    assert run_evals.FAKE_BANNER in md
    assert "x1: expected `needs_review`, got `auto_approved`" in md


def _check_results_file(path: Path):
    rep = json.loads(path.read_text(encoding="utf-8"))
    head = metrics.headline_from_per_invoice(rep["per_invoice"])
    for key in ("field_accuracy", "line_item_f1", "routing_accuracy"):
        assert round(rep[key], 4) == head[key], f"{path.name}: {key} does not match per_invoice"
    assert rep["invoice_count"] == len(rep["per_invoice"])


def test_committed_results_json_matches_its_per_invoice():
    """A hand-edited results.json (the file /stats shows) fails here."""
    path = EVALS_DIR / "results.json"
    if not path.is_file():
        pytest.skip("no real-provider results.json committed yet")
    _check_results_file(path)
    rep = json.loads(path.read_text(encoding="utf-8"))
    assert rep["provider"] != "fake"
