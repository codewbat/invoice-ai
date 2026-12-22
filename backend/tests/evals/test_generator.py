"""evals/generate.py (backend-design §9.2) and a tiny end-to-end run_evals run."""

import json
from datetime import date
from decimal import Decimal

import generate
import pytest
import run_evals
from PIL import Image

from app.schemas import FIELD_KEYS, InvoiceFields
from app.validation.rules import GSTIN_RE, route_status, validate_invoice

TODAY = date(2026, 12, 22)
HIGH_CONF = {k: 0.95 for k in FIELD_KEYS}


def _issues(gt):
    return validate_invoice(InvoiceFields.model_validate(gt["fields"]), HIGH_CONF, [],
                            today=TODAY)


def test_generate_count_3_into_tmp(tmp_path, capsys):
    assert generate.main(["--count", "3", "--out", str(tmp_path)]) == 0
    jsons = sorted(tmp_path.glob("*.json"))
    assert [p.name for p in jsons] == ["inv_001.json", "inv_002.json", "inv_003.json"]
    for p in jsons:
        gt = json.loads(p.read_text(encoding="utf-8"))
        img_path = tmp_path / gt["file"]
        assert img_path.is_file()
        with Image.open(img_path) as im:
            assert im.format == "PNG" and im.width >= 600
        assert gt["layout"] in {"classic", "modern", "receipt"}
        assert set(gt["fields"]) == set(FIELD_KEYS)
        assert route_status(_issues(gt)) == gt["expected_status"]
    assert "wrote 3 invoices" in capsys.readouterr().out


def test_generation_is_deterministic(tmp_path):
    a, b = tmp_path / "a", tmp_path / "b"
    generate.main(["--count", "3", "--seed", "7", "--out", str(a)])
    generate.main(["--count", "3", "--seed", "7", "--out", str(b)])
    for p in a.iterdir():
        assert p.read_bytes() == (b / p.name).read_bytes(), p.name


def test_plan_20_matches_spec():
    specs = generate.plan_invoices(42, 20)
    gts = [generate.ground_truth(s) for s in specs]
    assert [g["id"] for g in gts] == [f"inv_{i:03d}" for i in range(1, 21)]
    bad = {g["id"]: g["injected_errors"] for g in gts if g["injected_errors"]}
    assert bad == {"inv_004": ["total_mismatch"], "inv_009": ["subtotal_mismatch"],
                   "inv_013": ["line_amount_mismatch"], "inv_016": ["invalid_gstin"],
                   "inv_019": ["total_mismatch"]}
    # each invoice's printed arithmetic produces exactly its injected error codes
    for g in gts:
        assert [i.code for i in _issues(g)] == g["injected_errors"], g["id"]
        assert g["expected_status"] == ("needs_review" if g["injected_errors"]
                                        else "auto_approved")
    assert sum(g["gst"] for g in gts) == 14
    currencies = sorted(g["fields"]["currency"] for g in gts if not g["gst"])
    assert currencies == ["EUR", "GBP", "INR", "INR", "USD", "USD"]
    assert {g["layout"] for g in gts} == {"classic", "modern", "receipt"}
    for g in gts:
        f = g["fields"]
        if g["gst"] and g["id"] != "inv_016":
            assert GSTIN_RE.fullmatch(f["vendor_gstin"])
        if not g["gst"]:
            assert f["vendor_gstin"] is None
        assert 1 <= len(f["line_items"]) <= 6
        assert date(2025, 1, 1) <= date.fromisoformat(f["invoice_date"]) <= date(2026, 11, 30)
    effects = [e for s in specs for e in s.effects]
    assert (effects.count("rotate"), effects.count("blur"), effects.count("noise")) == (4, 3, 2)


def test_fewer_than_20_keeps_fixed_error_ids():
    gts = [generate.ground_truth(s) for s in generate.plan_invoices(42, 10)]
    assert len(gts) == 10
    assert [g["id"] for g in gts if g["injected_errors"]] == ["inv_004", "inv_009"]


@pytest.mark.parametrize(("d", "cur", "out"), [
    ("118000.5", "INR", "1,18,000.50"), ("1234567.891", "INR", "12,34,567.89"),
    ("999", "INR", "999.00"), ("118000.5", "USD", "118,000.50"), ("0.5", "INR", "0.50"),
])
def test_money_format(d, cur, out):
    assert generate.fmt_money(Decimal(d), cur) == out


def test_date_formats():
    d = date(2026, 3, 5)
    assert [generate.fmt_date(d, i) for i in range(4)] == [
        "05/03/2026", "05-Mar-2026", "March 5, 2026", "2026-03-05"]


def test_committed_dataset_is_consistent():
    data = generate.DEFAULT_OUT
    jsons = sorted(data.glob("inv_*.json"))
    assert len(jsons) == 20
    for p in jsons:
        gt = json.loads(p.read_text(encoding="utf-8"))
        assert (data / gt["file"]).is_file()
        assert [i.code for i in _issues(gt)] == gt["injected_errors"], gt["id"]


def test_run_evals_fake_writes_only_fake_files(tmp_path, monkeypatch):
    monkeypatch.setenv("FAKE_LATENCY_MS", "0")
    data = tmp_path / "data"
    generate.main(["--count", "3", "--out", str(data)])
    prefix = tmp_path / "out" / "results"
    assert run_evals.main(["--provider", "fake", "--data", str(data),
                           "--out-prefix", str(prefix)]) == 0
    written = sorted(p.name for p in prefix.parent.iterdir())
    assert written == ["results.fake.json", "results.fake.md"]
    rep = json.loads((prefix.parent / "results.fake.json").read_text(encoding="utf-8"))
    assert rep["provider"] == "fake" and rep["model"] == "fake"
    assert rep["invoice_count"] == 3 and rep["failures"] == 0
    # FakeProvider echoes ground truth, so the pipeline must reproduce it exactly
    assert rep["field_accuracy"] == 1.0 and rep["line_item_f1"] == 1.0
    assert rep["routing_accuracy"] == 1.0
    assert len(rep["dataset_sha256"]) == 64
    md = (prefix.parent / "results.fake.md").read_text(encoding="utf-8")
    assert run_evals.FAKE_BANNER in md
