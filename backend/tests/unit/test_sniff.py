import pytest

from app.services.sniff import sniff_mime
from tests.conftest import jpeg_bytes, pdf_bytes, png_bytes, webp_bytes


@pytest.mark.parametrize(
    ("data", "mime"),
    [
        (png_bytes(), "image/png"),
        (jpeg_bytes(), "image/jpeg"),
        (webp_bytes(), "image/webp"),
        (pdf_bytes(), "application/pdf"),
        (b"\n  %PDF-1.7 rest", "application/pdf"),
        (b"garbage header" + b"%PDF-1.4", "application/pdf"),
    ],
)
def test_known_magic(data, mime):
    assert sniff_mime(data) == mime


@pytest.mark.parametrize(
    "data",
    [b"", b"hello world", b"GIF89a....", b"RIFF\x00\x00\x00\x00WAVE", b"\x89PN", b"PK\x03\x04"],
)
def test_unknown_is_none(data):
    assert sniff_mime(data) is None


def test_pdf_marker_after_1024_bytes_is_ignored():
    assert sniff_mime(b"x" * 1024 + b"%PDF-1.4") is None
