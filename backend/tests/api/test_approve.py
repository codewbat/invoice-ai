import uuid


def test_approve_then_approve_again(client, upload):
    inv = upload("bad").json()
    r = client.post(f"/invoices/{inv['id']}/approve")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "approved"
    assert body["approved_at"] is not None and body["approved_at"].endswith("Z")
    assert body["updated_at"] == body["approved_at"]
    assert body["issues"] == inv["issues"]  # issues are kept: the human overrides
    again = client.post(f"/invoices/{inv['id']}/approve")
    assert again.status_code == 409
    assert again.json()["error"]["code"] == "invalid_state"


def test_approve_auto_approved(client, upload):
    inv = upload("good").json()
    assert client.post(f"/invoices/{inv['id']}/approve").json()["status"] == "approved"


def test_approve_404_422(client):
    assert client.post(f"/invoices/{uuid.uuid4()}/approve").status_code == 404
    assert client.post("/invoices/xyz/approve").status_code == 422
