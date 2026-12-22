"""/invoices routes (backend-design §8.3).

GET /invoices/export.xlsx is declared BEFORE /invoices/{id}: Starlette matches routes in
declaration order and `id: uuid.UUID` would otherwise turn "export.xlsx" into a 422.
"""

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, File, Query, Response, UploadFile
from fastapi.responses import FileResponse

from app.api.deps import get_service
from app.errors import ApiError
from app.schemas import Invoice, InvoicePatch, InvoiceStatus
from app.services.export_service import XLSX_MIME, build_workbook, export_filename
from app.services.invoice_service import InvoiceService

router = APIRouter(tags=["invoices"])

Service = Annotated[InvoiceService, Depends(get_service)]
UploadPart = Annotated[UploadFile | None, File()]


@router.post("/invoices", status_code=201, response_model=Invoice,
             operation_id="uploadInvoice")
def upload(response: Response, svc: Service, file: UploadPart = None) -> Invoice:
    if file is None:
        raise ApiError(400, "missing_file", "Multipart part 'file' is required")
    data = file.file.read(svc.settings.max_upload_bytes + 1)
    invoice = svc.upload(file.filename, data, file.content_type)
    response.headers["Location"] = f"/invoices/{invoice.id}"
    return invoice


@router.get("/invoices", response_model=list[Invoice], operation_id="listInvoices")
def list_invoices(svc: Service, status: InvoiceStatus | None = None,
                  limit: Annotated[int, Query(ge=1, le=200)] = 50,
                  offset: Annotated[int, Query(ge=0)] = 0) -> list[Invoice]:
    return svc.list(status, limit, offset)


@router.get("/invoices/export.xlsx", response_class=Response,
            operation_id="exportInvoicesXlsx",
            responses={200: {"content": {XLSX_MIME: {}}, "description": "The workbook"}})
def export_xlsx(svc: Service, status: InvoiceStatus | None = None) -> Response:
    invoices = svc.export_rows(status)
    data = build_workbook(invoices)
    return Response(content=data, media_type=XLSX_MIME, headers={
        "Content-Disposition": f'attachment; filename="{export_filename(svc.today())}"',
        "X-Invoice-Count": str(len(invoices)),
    })


@router.get("/invoices/{id}", response_model=Invoice, operation_id="getInvoice")
def get_invoice(id: uuid.UUID, svc: Service) -> Invoice:
    return svc.get(str(id))


@router.patch("/invoices/{id}", response_model=Invoice, operation_id="patchInvoice")
def patch_invoice(id: uuid.UUID, body: InvoicePatch,
                  svc: Service) -> Invoice:
    return svc.patch(str(id), body)


@router.post("/invoices/{id}/approve", response_model=Invoice, operation_id="approveInvoice")
def approve_invoice(id: uuid.UUID, svc: Service) -> Invoice:
    return svc.approve(str(id))


@router.get("/invoices/{id}/file", response_class=FileResponse, operation_id="getInvoiceFile")
def get_invoice_file(id: uuid.UUID, svc: Service) -> FileResponse:
    row, path = svc.file_path(str(id))
    return FileResponse(path, media_type=row.mime_type,
                        headers={"Content-Disposition": f'inline; filename="{row.file_name}"'})
