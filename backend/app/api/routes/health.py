"""GET /health."""

from fastapi import APIRouter, Request

from app.core.config import API_VERSION
from app.schemas import Health

router = APIRouter(tags=["system"])


@router.get("/health", response_model=Health, operation_id="getHealth")
def health(request: Request) -> Health:
    settings = request.app.state.settings
    provider = request.app.state.provider
    return Health(version=API_VERSION, demo_mode=settings.resolved_provider == "fake",
                  model=provider.model_id)
