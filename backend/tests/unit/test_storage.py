from datetime import datetime

import pytest

from app.services.storage import FileStore, sanitize_filename

NOW = datetime(2026, 12, 22, 10, 15, 30)


@pytest.mark.parametrize(
    ("name", "expected"),
    [
        ("invoice.png", "invoice.png"),
        ("C:\\Users\\me\\scan 01.pdf", "scan 01.pdf"),
        ("../../etc/passwd", "passwd"),
        ("bill (copy)#1.jpg", "bill _copy_1.jpg"),
        ("...hidden.png", "hidden.png"),
        ("  .x.webp", "x.webp"),
        ("a\x00b\x1fc.png", "abc.png"),
        ("रसीद.png", "_.png"),
        (None, "upload.png"),
        ("", "upload.png"),
        ("...", "upload.png"),
    ],
)
def test_sanitize_filename(name, expected):
    assert sanitize_filename(name, "png") == expected


def test_sanitize_truncates_to_200():
    assert len(sanitize_filename("a" * 500 + ".png", "png")) == 200


def test_save_path_scheme_and_bytes(tmp_path):
    store = FileStore(tmp_path / "up")
    rel = store.save("abc", "image/jpeg", b"\xff\xd8\xffdata", NOW)
    assert rel == "2026/12/abc.jpg"
    path = store.path_for(rel)
    assert path is not None and path.read_bytes() == b"\xff\xd8\xffdata"
    assert not list((tmp_path / "up").rglob("*.tmp"))


@pytest.mark.parametrize(
    ("mime", "ext"),
    [("image/png", "png"), ("image/webp", "webp"), ("application/pdf", "pdf")],
)
def test_extension_from_mime(tmp_path, mime, ext):
    assert FileStore(tmp_path).save("id1", mime, b"x", NOW).endswith(f"id1.{ext}")


@pytest.mark.parametrize("rel", ["../outside.png", "../../x", "2026/../../evil.pdf", ""])
def test_path_for_rejects_traversal(tmp_path, rel):
    (tmp_path / "outside.png").write_bytes(b"x")
    assert FileStore(tmp_path / "up").path_for(rel) is None
