"""GET /stats."""

from typing import Annotated

from fastapi import APIRouter, Depends

from app.api.deps import get_service
from app.schemas import Stats
from app.services.invoice_service import InvoiceService
from app.services.stats_service import compute_stats

router = APIRouter(tags=["stats"])


@router.get("/stats", response_model=Stats, operation_id="getStats")
def get_stats(svc: Annotated[InvoiceService, Depends(get_service)]) -> Stats:
    return compute_stats(svc.repo.all(), svc.settings.evals_dir)
