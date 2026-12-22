"""Each contract/examples/*.json validates against its OpenAPI schema (jsonschema Draft
2020-12) and loads into the matching Pydantic model (backend-design §10)."""

import json

import pytest
from jsonschema import Draft202012Validator
from pydantic import TypeAdapter

from app import schemas
from tests.contract._schema import EXAMPLES_DIR, SPEC, assert_valid

EXAMPLES = {
    "invoice_auto_approved.json": ("Invoice", False),
    "invoice_needs_review.json": ("Invoice", False),
    "invoice_list.json": ("Invoice", True),
    "stats.json": ("Stats", False),
    "error_unsupported_file.json": ("Error", False),
    "patch_request.json": ("InvoicePatch", False),
}


def test_every_example_file_is_mapped():
    assert sorted(p.name for p in EXAMPLES_DIR.glob("*.json")) == sorted(EXAMPLES)


@pytest.mark.parametrize("name", sorted(EXAMPLES))
def test_example_validates_against_contract(name):
    schema_name, array = EXAMPLES[name]
    body = json.loads((EXAMPLES_DIR / name).read_text(encoding="utf-8"))
    assert_valid(schema_name, body, array=array)


@pytest.mark.parametrize("name", sorted(EXAMPLES))
def test_example_loads_into_pydantic_model(name):
    schema_name, array = EXAMPLES[name]
    body = json.loads((EXAMPLES_DIR / name).read_text(encoding="utf-8"))
    model = getattr(schemas, schema_name)
    adapter = TypeAdapter(list[model] if array else model)
    obj = adapter.validate_python(body)
    dumped = adapter.dump_python(obj, mode="json", exclude_unset=schema_name == "InvoicePatch")
    assert dumped == body  # round-trips to the identical JSON


def test_contract_schemas_are_valid_2020_12():
    for schema in SPEC["components"]["schemas"].values():
        Draft202012Validator.check_schema(schema)


def test_pydantic_models_cover_every_contract_schema():
    inline = {"FieldConfidence"}  # modelled inline as Invoice.field_confidence: dict[FieldKey, float]
    missing = [n for n in SPEC["components"]["schemas"]
               if n not in inline and not hasattr(schemas, n)]
    assert not missing, f"contract schemas without a Pydantic model: {missing}"
