import uuid

from app.schemas import Invoice


def test_empty_list(client):
    r = client.get("/invoices")
    assert r.status_code == 200 and r.json() == []


def test_list_newest_first_filter_and_paging(client, upload):
    ids = [upload(s).json()["id"] for s in ("good", "bad", "usd")]
    listed = client.get("/invoices").json()
    assert {i["id"] for i in listed} == set(ids)
    keys = [(i["created_at"], i["id"]) for i in listed]
    assert keys == sorted(keys, reverse=True)
    for i in listed:
        Invoice.model_validate(i)
    nr = client.get("/invoices", params={"status": "needs_review"}).json()
    assert [i["id"] for i in nr] == [ids[1]]
    assert len(client.get("/invoices", params={"limit": 2}).json()) == 2
    page2 = client.get("/invoices", params={"limit": 2, "offset": 2}).json()
    assert [i["id"] for i in page2] == [listed[2]["id"]]


def test_list_bad_params(client):
    for params in ({"limit": 0}, {"limit": 201}, {"offset": -1}, {"status": "bogus"},
                   {"limit": "x"}):
        r = client.get("/invoices", params=params)
        assert r.status_code == 422, params
        assert r.json()["error"]["code"] == "validation_error"
        assert r.json()["error"]["details"]["errors"]


def test_get_one(client, upload):
    created = upload("good").json()
    r = client.get(f"/invoices/{created['id']}")
    assert r.status_code == 200
    assert r.json() == created


def test_get_unknown_404(client):
    missing = str(uuid.uuid4())
    r = client.get(f"/invoices/{missing}")
    assert r.status_code == 404
    assert r.json()["error"] == {"code": "not_found", "message": f"Invoice {missing} not found",
                                 "details": None}


def test_get_bad_uuid_422(client):
    r = client.get("/invoices/not-a-uuid")
    assert r.status_code == 422
    assert r.json()["error"]["code"] == "validation_error"
