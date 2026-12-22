"""FastAPI app factory (backend-design §8.1)."""

import logging
from collections.abc import Callable
from datetime import date

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.api.routes import health, invoices, stats
from app.core.config import API_VERSION, Settings, get_settings
from app.core.timeutil import utc_today
from app.db.repo import InvoiceRepo
from app.db.session import init_db, make_engine
from app.errors import _body, register_error_handlers
from app.graph.build import InvoicePipeline
from app.llm.base import LLMProvider
from app.llm.factory import make_provider
from app.services.invoice_service import InvoiceService
from app.services.storage import FileStore


def create_app(settings: Settings | None = None, *, provider: LLMProvider | None = None,
               today_fn: Callable[[], date] = utc_today) -> FastAPI:
    settings = settings or get_settings()
    provider = provider or make_provider(settings)
    engine = make_engine(settings)
    init_db(engine)
    settings.upload_dir.mkdir(parents=True, exist_ok=True)

    app = FastAPI(title="InvoiceAI API", version=API_VERSION)
    app.state.settings = settings
    app.state.provider = provider
    app.state.engine = engine
    app.state.service = InvoiceService(
        settings, InvoiceRepo(engine), FileStore(settings.upload_dir),
        InvoicePipeline(provider, settings, today_fn=today_fn), today_fn=today_fn,
    )
    logging.basicConfig(level=logging.INFO,
                        format="%(asctime)s %(levelname)s %(name)s %(message)s")
    log = logging.getLogger("app")

    # 1) catch-all FIRST so it ends up INSIDE CORSMiddleware (last added = outermost),
    #    which means 500 envelopes also carry CORS headers.
    @app.middleware("http")
    async def catch_unhandled(request: Request, call_next):
        try:
            return await call_next(request)
        except Exception:
            log.exception("unhandled error on %s %s", request.method, request.url.path)
            return JSONResponse(status_code=500,
                                content=_body("internal_error", "Internal server error"))

    # 2) CORS second -> outermost user middleware.
    origins = settings.cors_origin_list
    if "*" in origins and settings.resolved_provider != "fake":
        log.warning("CORS_ORIGINS='*' with a real LLM provider; restrict it to your web origin")
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"] if "*" in origins else origins,
        allow_methods=["GET", "POST", "PATCH", "OPTIONS"],
        allow_headers=["Content-Type"],
        expose_headers=["Location", "Content-Disposition", "X-Invoice-Count"],
        allow_credentials=False,
    )
    register_error_handlers(app)
    app.include_router(health.router)
    app.include_router(invoices.router)  # export route declared before /invoices/{id}
    app.include_router(stats.router)
    return app


app = create_app()
