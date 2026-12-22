import uuid

from app.schemas import Invoice


def _patch(client, id, fields):
    return client.patch(f"/invoices/{id}", json={"fields": fields})


def test_fix_total_clears_issues_but_keeps_needs_review(client, upload):
    inv = upload("bad").json()
    assert inv["status"] == "needs_review"
    r = _patch(client, inv["id"], {"total": 8850})
    assert r.status_code == 200, r.text
    out = Invoice.model_validate(r.json())
    assert out.issues == []
    assert out.status == "needs_review"  # an edit never auto-approves
    assert r.json()["fields"]["total"] == 8850.0
    assert r.json()["field_confidence"]["total"] == 1.0
    assert r.json()["updated_at"] >= inv["updated_at"]


def test_absent_keys_unchanged_null_clears(client, upload):
    inv = upload("good").json()
    r = _patch(client, inv["id"], {"vendor_gstin": None})
    assert r.status_code == 200
    body = r.json()
    assert body["fields"]["vendor_gstin"] is None
    assert body["field_confidence"]["vendor_gstin"] == 1.0
    for k in ("vendor_name", "invoice_number", "total", "line_items"):
        assert body["fields"][k] == inv["fields"][k]
        if k in inv["field_confidence"]:
            assert body["field_confidence"][k] == inv["field_confidence"][k]


def test_breaking_edit_moves_to_needs_review(client, upload):
    inv = upload("good").json()
    assert inv["status"] == "auto_approved"
    r = _patch(client, inv["id"], {"total": 1})
    assert r.status_code == 200
    assert r.json()["status"] == "needs_review"
    assert "total_mismatch" in [i["code"] for i in r.json()["issues"]]


def test_clearing_required_field_adds_missing_field(client, upload):
    inv = upload("good").json()
    r = _patch(client, inv["id"], {"vendor_name": None})
    assert r.json()["status"] == "needs_review"
    assert {"field": "vendor_name", "code": "missing_field",
            "message": "vendor_name is required but missing"} in r.json()["issues"]


def test_line_items_replace_whole_list(client, upload):
    inv = upload("good").json()
    new_lines = [{"description": "Single item", "quantity": 1, "unit_price": 7500,
                  "amount": 7500}]
    r = _patch(client, inv["id"], {"line_items": new_lines})
    assert r.status_code == 200
    lines = r.json()["fields"]["line_items"]
    assert len(lines) == 1 and lines[0]["description"] == "Single item"
    assert r.json()["field_confidence"]["line_items"] == 1.0
    assert r.json()["status"] == "auto_approved"
    assert r.json()["issues"] == []


def test_patch_is_persisted(client, upload):
    inv = upload("good").json()
    _patch(client, inv["id"], {"invoice_number": "NEW-1"})
    assert client.get(f"/invoices/{inv['id']}").json()["fields"]["invoice_number"] == "NEW-1"


def test_patch_validation_errors(client, upload):
    inv = upload("good").json()
    bad_bodies = [
        {"fields": {}},
        {"fields": {"line_items": None}},
        {"fields": {"unknown": 1}},
        {"fields": {"total": "abc"}},
        {"fields": {"total": 1}, "extra": True},
        {},
    ]
    for body in bad_bodies:
        r = client.patch(f"/invoices/{inv['id']}", json=body)
        assert r.status_code == 422, body
        assert r.json()["error"]["code"] == "validation_error"


def test_patch_404_and_bad_uuid(client):
    assert _patch(client, str(uuid.uuid4()), {"total": 1}).status_code == 404
    assert _patch(client, "nope", {"total": 1}).status_code == 422


def test_patch_approved_409(client, upload):
    inv = upload("good").json()
    client.post(f"/invoices/{inv['id']}/approve")
    r = _patch(client, inv["id"], {"total": 1})
    assert r.status_code == 409
    assert r.json()["error"] == {"code": "invalid_state",
                                 "message": "Invoice is approved and can no longer be edited",
                                 "details": {"status": "approved"}}
