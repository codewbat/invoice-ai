"""openapi.yaml is a valid OpenAPI document, and the app serves exactly its routes."""

from openapi_spec_validator import validate

from tests.contract._schema import SPEC

METHODS = {"get", "post", "put", "patch", "delete", "head", "options"}


def _ops(paths: dict) -> set[tuple[str, str]]:
    return {(p, m) for p, item in paths.items() for m in item if m in METHODS}


def test_openapi_yaml_is_valid():
    validate(SPEC)


def test_version_matches_api_version():
    from app.core.config import API_VERSION

    assert SPEC["info"]["version"] == API_VERSION


def test_export_path_declared_before_item_path():
    paths = list(SPEC["paths"])
    assert paths.index("/invoices/export.xlsx") < paths.index("/invoices/{id}")


def test_app_routes_match_contract(app):
    served = _ops(app.openapi()["paths"])
    declared = _ops(SPEC["paths"])
    assert served - declared == set(), "served but not in contract"
    assert declared - served == set(), "in contract but not served"


def test_operation_ids_present_in_contract():
    ids = [op["operationId"] for item in SPEC["paths"].values()
           for m, op in item.items() if m in METHODS]
    assert len(ids) == len(set(ids))
