"""prepare node: uploaded file -> PNG page image (raises CorruptFileError)."""

from app.core.config import Settings
from app.graph.imaging import prepare_image
from app.graph.state import InvoiceState


def prepare_node(state: InvoiceState, *, settings: Settings) -> dict:
    png = prepare_image(
        state["file_bytes"],
        state["mime_type"],
        pdf_scale=settings.pdf_render_scale,
        max_side=settings.max_image_side,
    )
    return {"image_png": png}
