"""Image preparation (backend-design §5.3): uploaded bytes -> PNG of the page sent to the model.

PDFs: first page rendered with pypdfium2. Images: decoded with Pillow (decompression-bomb
guarded), EXIF-rotated. Both: RGB, downscaled to max_side, saved as PNG.
"""

import warnings
from io import BytesIO

import pypdfium2
from PIL import Image, ImageOps, UnidentifiedImageError

from app.core.exceptions import CorruptFileError

Image.MAX_IMAGE_PIXELS = 50_000_000


def _render_pdf_first_page(data: bytes, scale: float) -> Image.Image:
    try:
        pdf = pypdfium2.PdfDocument(data)
    except Exception as e:
        raise CorruptFileError("The PDF could not be opened") from e
    page = None
    try:
        if len(pdf) == 0:
            raise CorruptFileError("The PDF has no pages")
        page = pdf[0]
        bitmap = page.render(scale=scale)
        try:
            return bitmap.to_pil().copy()  # copy: detach from the pdfium buffer before closing
        finally:
            bitmap.close()
    except CorruptFileError:
        raise
    except Exception as e:
        raise CorruptFileError("The first PDF page could not be rendered") from e
    finally:
        if page is not None:
            page.close()
        pdf.close()


def _decode_image(data: bytes) -> Image.Image:
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", Image.DecompressionBombWarning)
            img = Image.open(BytesIO(data))
            img.load()
            return ImageOps.exif_transpose(img)
    except (
        UnidentifiedImageError,
        OSError,
        ValueError,
        SyntaxError,
        Image.DecompressionBombError,
        Image.DecompressionBombWarning,
    ) as e:
        raise CorruptFileError("The image could not be decoded") from e


def prepare_image(
    data: bytes, mime: str, *, pdf_scale: float = 2.0, max_side: int = 2048
) -> bytes:
    """Return PNG bytes of the page to send to the model. Raises CorruptFileError."""
    if not data:
        raise CorruptFileError("The file is empty")
    if mime == "application/pdf":
        img = _render_pdf_first_page(data, pdf_scale)
    else:
        img = _decode_image(data)
    try:
        if img.mode != "RGB":
            if img.mode in ("RGBA", "LA", "PA") or (img.mode == "P" and "transparency" in img.info):
                rgba = img.convert("RGBA")
                bg = Image.new("RGB", rgba.size, (255, 255, 255))  # flatten alpha onto white
                bg.paste(rgba, mask=rgba.getchannel("A"))
                img = bg
            else:
                img = img.convert("RGB")
        if max(img.size) > max_side:
            img.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
        out = BytesIO()
        img.save(out, format="PNG", optimize=False)
        return out.getvalue()
    except (OSError, ValueError) as e:
        raise CorruptFileError("The image could not be converted") from e
