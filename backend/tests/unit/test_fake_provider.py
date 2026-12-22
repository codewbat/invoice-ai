import hashlib
import io
import json
from datetime import date
from pathlib import Path

import pytest
from PIL import Image

from app.core.config import REPO_DIR, Settings
from app.graph.normalize import normalize_output
from app.llm.base import ExtractionRequest, LLMProvider
from app.llm.factory import make_provider
from app.llm.fake import CANNED, FakeProvider, gt_confidence
from app.schemas import FIELD_KEYS, Invoice
from app.validation.rules import route_status, validate_invoice

EXAMPLES = REPO_DIR / "contract" / "examples"
TODAY = date(2026, 12, 22)


def _req(data: bytes, name: str = "upload.png") -> ExtractionRequest:
    return ExtractionRequest(image_png=data, original_bytes=data, mime_type="image/png",
                             file_name=name, sha256=hashlib.sha256(data).hexdigest())


def _png(color) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (20, 20), color).save(buf, "PNG")
    return buf.getvalue()


@pytest.fixture
def eval_dir(tmp_path) -> Path:
    d = tmp_path / "data"
    d.mkdir()
    (d / "inv_001.png").write_bytes(_png("blue"))
    gt = {"id": "inv_001", "file": "inv_001.png", "fields": dict(CANNED[1]) | {"total": 999.0},
          "expected_status": "needs_review", "injected_errors": []}
    gt["fields"].pop("confidence")
    (d / "inv_001.json").write_text(json.dumps(gt), encoding="utf-8")
    (d / "broken.json").write_text("{not json", encoding="utf-8")
    return d


def test_protocol_and_model_id(tmp_path):
    p = FakeProvider(tmp_path, 0)
    assert isinstance(p, LLMProvider) and p.model_id == "fake"


def test_hash_hit(eval_dir):
    data = (eval_dir / "inv_001.png").read_bytes()
    r = FakeProvider(eval_dir, 0).extract(_req(data, "renamed.png"))
    assert r.model == "fake" and r.data["total"] == 999.0
    assert r.data["vendor_name"] == "Northwind Cloud LLC"
    assert r.data["confidence"] == gt_confidence("inv_001")
    assert all(0.90 <= v <= 0.99 for v in r.data["confidence"].values())
    assert set(r.data["confidence"]) == set(FIELD_KEYS)


def test_stem_hit_case_insensitive(eval_dir):
    r = FakeProvider(eval_dir, 0).extract(_req(_png("green"), "INV_001.JPG"))
    assert r.data["total"] == 999.0


def test_miss_uses_canned_by_hash(eval_dir):
    data = _png("yellow")
    r = FakeProvider(eval_dir, 0).extract(_req(data, "nope.png"))
    idx = int(hashlib.sha256(data).hexdigest()[:8], 16) % 3
    assert r.data == CANNED[idx]


def test_missing_dir_falls_back_to_canned(tmp_path):
    r = FakeProvider(tmp_path / "missing", 0).extract(_req(_png("red"), "inv_001.png"))
    assert r.data in CANNED


def test_deterministic_and_deep_copied(eval_dir):
    p = FakeProvider(eval_dir, 0)
    a = p.extract(_req(_png("yellow")))
    a.data["line_items"].append("mutated")
    a.data["confidence"]["total"] = 0
    b = p.extract(_req(_png("yellow")))
    assert b.data == FakeProvider(eval_dir, 0).extract(_req(_png("yellow"))).data
    assert "mutated" not in b.data["line_items"]


def test_latency_sleep(tmp_path):
    sleeps = []
    FakeProvider(tmp_path, 120, sleep_fn=sleeps.append).extract(_req(_png("red")))
    assert sleeps == [0.12]
    FakeProvider(tmp_path, 0, sleep_fn=sleeps.append).extract(_req(_png("red")))
    assert sleeps == [0.12]


def test_real_eval_data_if_present():
    data_dir = REPO_DIR / "evals" / "data"
    gts = sorted(data_dir.glob("inv_*.json")) if data_dir.is_dir() else []
    if not gts:
        pytest.skip("evals/data not generated yet (B3)")
    p = FakeProvider(data_dir, 0)
    for jp in gts:
        gt = json.loads(jp.read_text(encoding="utf-8"))
        img = (data_dir / gt["file"]).read_bytes()
        r = p.extract(_req(img, "x" + gt["file"]))
        conf = r.data.pop("confidence")
        assert r.data == gt["fields"] and set(conf) == set(FIELD_KEYS)


@pytest.mark.parametrize("idx,example", [(0, "invoice_auto_approved.json"),
                                         (2, "invoice_needs_review.json")])
def test_canned_matches_contract_examples(idx, example):
    ex = Invoice.model_validate_json((EXAMPLES / example).read_text(encoding="utf-8"))
    fields, conf, errs = normalize_output(CANNED[idx])
    assert errs == []
    assert fields == ex.fields
    assert conf == ex.field_confidence
    issues = validate_invoice(fields, conf, errs, today=TODAY)
    if not validate_invoice(type(fields)(), {}, [], today=TODAY):
        pytest.skip("B3 validate_invoice still a stub; fields/confidence verified")
    assert issues == ex.issues
    assert route_status(issues) == ex.status


def test_canned_1_is_clean():
    fields, conf, errs = normalize_output(CANNED[1])
    assert errs == [] and fields.vendor_gstin is None and set(conf) == set(FIELD_KEYS)
    assert fields.subtotal + fields.tax_total == fields.total


def test_factory(tmp_path):
    s = Settings(_env_file=None, llm_provider="auto", evals_dir=tmp_path, fake_latency_ms=0)
    p = make_provider(s)
    assert isinstance(p, FakeProvider) and p.model_id == "fake"
    from app.llm.gemini import GeminiProvider

    g = make_provider(Settings(_env_file=None, llm_provider="auto", gemini_api_key="test-key",
                               gemini_model="gemini-x"))
    assert isinstance(g, GeminiProvider) and g.model_id == "gemini-x"
    with pytest.raises(ValueError):
        make_provider(Settings(_env_file=None, llm_provider="gemini"))
