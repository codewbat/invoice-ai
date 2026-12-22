"""FastAPI dependencies (backend-design §2)."""

from fastapi import Request

from app.core.config import Settings
from app.services.invoice_service import InvoiceService


def get_settings_dep(request: Request) -> Settings:
    return request.app.state.settings


def get_service(request: Request) -> InvoiceService:
    return request.app.state.service
