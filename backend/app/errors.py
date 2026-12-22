"""Error envelope and exception handlers (backend-design §8.2).

Every non-2xx response is {"error": {"code", "message", "details"}}.
Domain exceptions (CorruptFileError -> 400 corrupt_file, ExtractionFailedError -> 502
extraction_failed) are converted to ApiError in the service/route layer.
"""

import logging
from typing import Any

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

log = logging.getLogger("app")


class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str, details: dict | None = None):
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message
        self.details = details


def _body(code: str, message: str, details: dict | None = None) -> dict[str, Any]:
    return {"error": {"code": code, "message": message, "details": details}}


def _json(status: int, code: str, message: str, details: dict | None = None,
          headers: dict[str, str] | None = None) -> JSONResponse:
    return JSONResponse(status_code=status, content=_body(code, message, details),
                        headers=headers)


async def api_error_handler(request: Request, exc: ApiError) -> JSONResponse:
    return _json(exc.status, exc.code, exc.message, exc.details)


async def validation_error_handler(request: Request, exc: RequestValidationError) -> JSONResponse:
    errors = exc.errors()
    # `file` sent as a plain text field instead of a file part
    is_upload = request.method == "POST" and request.url.path.rstrip("/") == "/invoices"
    if is_upload and any(tuple(e.get("loc", ())[:2]) == ("body", "file") for e in errors):
        return _json(400, "missing_file", "Multipart part 'file' is required")
    details = {"errors": jsonable_encoder(errors, exclude={"input", "ctx", "url"})}
    return _json(422, "validation_error", "Request validation failed", details)


async def http_exception_handler(request: Request, exc: StarletteHTTPException) -> JSONResponse:
    headers = getattr(exc, "headers", None)
    if exc.status_code == 404:
        return _json(404, "not_found", "Not found", {"path": request.url.path}, headers)
    if exc.status_code == 405:
        return _json(405, "validation_error", "Method not allowed",
                     {"method": request.method}, headers)
    code = "internal_error" if exc.status_code >= 500 else "validation_error"
    message = str(exc.detail) if exc.detail else "Request failed"
    return _json(exc.status_code, code, message, None, headers)


async def unhandled_exception_handler(request: Request, exc: Exception) -> JSONResponse:
    log.exception("unhandled error on %s %s", request.method, request.url.path, exc_info=exc)
    return _json(500, "internal_error", "Internal server error")


def register_error_handlers(app: FastAPI) -> None:
    app.add_exception_handler(ApiError, api_error_handler)
    app.add_exception_handler(RequestValidationError, validation_error_handler)
    app.add_exception_handler(StarletteHTTPException, http_exception_handler)
    app.add_exception_handler(Exception, unhandled_exception_handler)
