import uuid
from pathlib import Path

from tests.conftest import pdf_bytes, png_bytes


def test_download_original_bytes(client):
    data = png_bytes((1, 2, 3))
    inv = client.post("/invoices", files={"file": ("good.png", data, "image/png")}).json()
    r = client.get(f"/invoices/{inv['id']}/file")
    assert r.status_code == 200
    assert r.content == data
    assert r.headers["content-type"] == "image/png"
    assert r.headers["content-disposition"] == 'inline; filename="good.png"'


def test_download_pdf(client):
    data = pdf_bytes()
    inv = client.post("/invoices", files={"file": ("bill.pdf", data, "application/pdf")}).json()
    r = client.get(f"/invoices/{inv['id']}/file")
    assert r.status_code == 200 and r.content == data
    assert r.headers["content-type"] == "application/pdf"


def test_file_missing_on_disk(client, settings):
    inv = client.post("/invoices", files={"file": ("good.png", png_bytes(), "image/png")}).json()
    for p in Path(settings.upload_dir).rglob(f"{inv['id']}.*"):
        p.unlink()
    r = client.get(f"/invoices/{inv['id']}/file")
    assert r.status_code == 404
    assert r.json()["error"]["code"] == "file_missing"


def test_file_unknown_invoice(client):
    r = client.get(f"/invoices/{uuid.uuid4()}/file")
    assert r.status_code == 404 and r.json()["error"]["code"] == "not_found"
