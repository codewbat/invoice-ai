import io

import pytest
from PIL import Image

from app.core.exceptions import CorruptFileError
from app.graph.imaging import prepare_image


def _img(fmt: str, size=(100, 60), mode="RGB", color="white", **save_kw) -> bytes:
    buf = io.BytesIO()
    Image.new(mode, size, color).save(buf, fmt, **save_kw)
    return buf.getvalue()


def _open(png: bytes) -> Image.Image:
    assert png.startswith(b"\x89PNG\r\n\x1a\n")
    return Image.open(io.BytesIO(png))


@pytest.mark.parametrize("fmt,mime", [("PNG", "image/png"), ("JPEG", "image/jpeg"),
                                      ("WEBP", "image/webp")])
def test_images_to_png(fmt, mime):
    im = _open(prepare_image(_img(fmt), mime))
    assert im.size == (100, 60) and im.mode == "RGB"


def test_rgba_flattened_to_rgb_white():
    im = _open(prepare_image(_img("PNG", mode="RGBA", color=(0, 0, 0, 0)), "image/png"))
    assert im.mode == "RGB" and im.getpixel((5, 5)) == (255, 255, 255)


def test_grayscale_converted():
    assert _open(prepare_image(_img("PNG", mode="L", color=128), "image/png")).mode == "RGB"


def test_downscale_keeps_aspect():
    im = _open(prepare_image(_img("PNG", size=(4000, 1000)), "image/png", max_side=2048))
    assert im.size == (2048, 512)


def test_exif_orientation_applied():
    img = Image.new("RGB", (100, 50), "white")
    exif = img.getexif()
    exif[0x0112] = 6  # rotate 90 CW on display
    buf = io.BytesIO()
    img.save(buf, "JPEG", exif=exif)
    assert _open(prepare_image(buf.getvalue(), "image/jpeg")).size == (50, 100)


def test_pdf_first_page_rendered():
    pages = [Image.new("RGB", (200, 300), "white"), Image.new("RGB", (400, 100), "black")]
    buf = io.BytesIO()
    pages[0].save(buf, "PDF", save_all=True, append_images=pages[1:], resolution=72)
    im = _open(prepare_image(buf.getvalue(), "application/pdf", pdf_scale=2.0))
    assert im.size == (400, 600)  # page 1 (portrait) at scale 2
    assert im.getpixel((10, 10)) == (255, 255, 255)


def test_pdf_render_downscaled():
    buf = io.BytesIO()
    Image.new("RGB", (1500, 1000), "white").save(buf, "PDF", resolution=72)
    im = _open(prepare_image(buf.getvalue(), "application/pdf", pdf_scale=2.0, max_side=1000))
    assert max(im.size) == 1000


@pytest.mark.parametrize("data,mime", [
    (b"", "image/png"),
    (b"\x89PNG\r\n\x1a\n" + b"\x00" * 30, "image/png"),
    (b"\xff\xd8\xff\xe0garbage", "image/jpeg"),
    (b"RIFF\x00\x00\x00\x00WEBPjunk", "image/webp"),
    (b"%PDF-1.7\nnot a pdf", "application/pdf"),
    (b"hello", "application/pdf"),
])
def test_corrupt(data, mime):
    with pytest.raises(CorruptFileError):
        prepare_image(data, mime)


def test_truncated_png_is_corrupt():
    data = _img("PNG", size=(300, 300), color="red")
    with pytest.raises(CorruptFileError):
        prepare_image(data[: len(data) // 2], "image/png")


def test_decompression_bomb_rejected(monkeypatch):
    monkeypatch.setattr(Image, "MAX_IMAGE_PIXELS", 1000)
    with pytest.raises(CorruptFileError):
        prepare_image(_img("PNG", size=(60, 60)), "image/png")  # 3600 px > limit -> warning
    with pytest.raises(CorruptFileError):
        prepare_image(_img("PNG", size=(100, 100)), "image/png")  # > 2x limit -> error
