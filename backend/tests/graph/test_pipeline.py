import io
from datetime import date

import pytest
from PIL import Image
from providers import AlwaysFailProvider, FlakyProvider, GarbageProvider, StaticProvider

from app.core.exceptions import CorruptFileError, ExtractionFailedError
from app.graph.build import InvoicePipeline, PipelineResult
from app.llm.fake import CANNED, FakeProvider
from app.validation import rules


def _rules_implemented() -> bool:
    from app.schemas import InvoiceFields

    return bool(rules.validate_invoice(InvoiceFields(), {}, [], today=date(2026, 12, 22)))


needs_rules = pytest.mark.skipif(
    not _rules_implemented(), reason="B3 validate_invoice still a stub returning []"
)


def _pipe(provider, settings, today, sleeps=None):
    return InvoicePipeline(
        provider, settings, today_fn=lambda: today,
        sleep_fn=(sleeps.append if sleeps is not None else lambda s: None),
    )


def _bytes_for_canned(idx: int) -> bytes:
    """A small PNG whose sha256 selects CANNED[idx] in FakeProvider (miss path)."""
    import hashlib

    for i in range(10_000):
        buf = io.BytesIO()
        Image.new("RGB", (40, 40), (i % 256, (i // 256) % 256, 7)).save(buf, "PNG")
        b = buf.getvalue()
        if int(hashlib.sha256(b).hexdigest()[:8], 16) % 3 == idx:
            return b
    raise AssertionError("unreachable")


def test_fake_happy_path_auto_approved(b2_settings, today):
    p = _pipe(FakeProvider(b2_settings.evals_dir / "data", 0), b2_settings, today)
    r = p.run(file_bytes=_bytes_for_canned(0), mime_type="image/png", file_name="a.png")
    assert isinstance(r, PipelineResult)
    assert r.status == "auto_approved"
    assert r.issues == []
    assert r.model == "fake" and r.attempts == 1
    assert r.fields.vendor_name == "Sharma Traders Pvt Ltd"
    assert r.field_confidence["vendor_gstin"] == 0.95
    assert r.extraction_errors == []


@needs_rules
def test_fake_canned_2_needs_review(b2_settings, today):
    p = _pipe(FakeProvider(b2_settings.evals_dir / "data", 0), b2_settings, today)
    r = p.run(file_bytes=_bytes_for_canned(2), mime_type="image/png", file_name="b.png")
    assert r.status == "needs_review"
    assert [(i.code, i.field) for i in r.issues] == [
        ("total_mismatch", "total"), ("low_confidence", "vendor_gstin")
    ]


def test_route_uses_issues(b2_settings, today, png, monkeypatch):
    from app.schemas import Issue

    monkeypatch.setattr(
        "app.graph.nodes.validate.validate_invoice",
        lambda *a, **k: [Issue(field="total", code="total_mismatch", message="x")],
    )
    r = _pipe(StaticProvider(), b2_settings, today).run(
        file_bytes=png, mime_type="image/png", file_name="x.png"
    )
    assert r.status == "needs_review" and len(r.issues) == 1


def test_validate_receives_today_threshold_and_errors(b2_settings, today, png, monkeypatch):
    seen = {}

    def spy(fields, conf, errs, *, today, threshold):
        seen.update(fields=fields, conf=conf, errs=errs, today=today, threshold=threshold)
        return []

    monkeypatch.setattr("app.graph.nodes.validate.validate_invoice", spy)
    data = dict(CANNED[1], total="abc")
    r = _pipe(StaticProvider(data), b2_settings, today).run(
        file_bytes=png, mime_type="image/png", file_name="x.png"
    )
    assert seen["today"] == today and seen["threshold"] == 0.7
    assert seen["errs"] == ["total"] and r.extraction_errors == ["total"]
    assert r.fields.total is None and r.attempts == 1  # per-field errors are not retried


def test_flaky_succeeds_on_third_attempt(b2_settings, today, png):
    prov = FlakyProvider(failures=2)
    r = _pipe(prov, b2_settings, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert r.attempts == 3 and len(prov.calls) == 3
    assert r.status == "auto_approved" and r.model == "static"


def test_always_retryable_fails_after_max_attempts(b2_settings, today, png):
    prov = AlwaysFailProvider(retryable=True, message="503 overloaded")
    with pytest.raises(ExtractionFailedError) as ei:
        _pipe(prov, b2_settings, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert ei.value.attempts == 3 and prov.calls == 3
    assert str(ei.value) == "503 overloaded"


def test_non_retryable_fails_after_one(b2_settings, today, png):
    prov = AlwaysFailProvider(retryable=False, message="Gemini API error 400")
    with pytest.raises(ExtractionFailedError) as ei:
        _pipe(prov, b2_settings, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert ei.value.attempts == 1 and prov.calls == 1


def test_max_attempts_setting_respected(b2_settings, today, png):
    s = b2_settings.model_copy(update={"llm_max_attempts": 5})
    prov = AlwaysFailProvider()
    with pytest.raises(ExtractionFailedError) as ei:
        _pipe(prov, s, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert ei.value.attempts == 5 and prov.calls == 5


def test_backoff_sleeps(b2_settings, today, png):
    s = b2_settings.model_copy(update={"llm_backoff_base_s": 1.0})
    sleeps: list[float] = []
    with pytest.raises(ExtractionFailedError):
        _pipe(AlwaysFailProvider(), s, today, sleeps).run(
            file_bytes=png, mime_type="image/png", file_name="x.png"
        )
    assert sleeps == [1.0, 2.0]


def test_no_sleep_on_first_success(b2_settings, today, png):
    sleeps: list[float] = []
    s = b2_settings.model_copy(update={"llm_backoff_base_s": 1.0})
    _pipe(StaticProvider(), s, today, sleeps).run(file_bytes=png, mime_type="image/png", file_name="x")
    assert sleeps == []


def test_unrecognisable_output_is_retried(b2_settings, today, png):
    prov = GarbageProvider(garbage=1)
    r = _pipe(prov, b2_settings, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert r.attempts == 2


def test_unrecognisable_output_exhausts(b2_settings, today, png):
    prov = GarbageProvider(garbage=99)
    with pytest.raises(ExtractionFailedError) as ei:
        _pipe(prov, b2_settings, today).run(file_bytes=png, mime_type="image/png", file_name="x.png")
    assert ei.value.attempts == 3 and "no recognisable" in str(ei.value)


def test_corrupt_file_propagates_without_llm_call(b2_settings, today):
    prov = StaticProvider()
    with pytest.raises(CorruptFileError):
        _pipe(prov, b2_settings, today).run(
            file_bytes=b"\x89PNG\r\n\x1a\nnot really", mime_type="image/png", file_name="x.png"
        )
    assert prov.calls == []


def test_request_carries_png_and_original(b2_settings, today):
    buf = io.BytesIO()
    Image.new("RGB", (30, 30), "red").save(buf, "JPEG")
    jpeg = buf.getvalue()
    prov = StaticProvider()
    _pipe(prov, b2_settings, today).run(file_bytes=jpeg, mime_type="image/jpeg", file_name="r.jpg")
    req = prov.calls[0]
    assert req.original_bytes == jpeg and req.mime_type == "image/jpeg"
    assert req.image_png.startswith(b"\x89PNG") and req.file_name == "r.jpg"
    import hashlib

    assert req.sha256 == hashlib.sha256(jpeg).hexdigest()


def test_pdf_upload_runs(b2_settings, today):
    buf = io.BytesIO()
    Image.new("RGB", (200, 280), "white").save(buf, "PDF")
    r = _pipe(StaticProvider(), b2_settings, today).run(
        file_bytes=buf.getvalue(), mime_type="application/pdf", file_name="x.pdf"
    )
    assert r.status == "auto_approved"


def test_pipeline_is_reusable(b2_settings, today, png):
    p = _pipe(FlakyProvider(failures=1), b2_settings, today)
    assert p.run(file_bytes=png, mime_type="image/png", file_name="a").attempts == 2
    assert p.run(file_bytes=png, mime_type="image/png", file_name="b").attempts == 1  # fresh state
