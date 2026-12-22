"""Contract schema validators (backend-design §10)."""

import yaml
from jsonschema import Draft202012Validator

from app.core.config import REPO_DIR

SPEC_PATH = REPO_DIR / "contract" / "openapi.yaml"
EXAMPLES_DIR = REPO_DIR / "contract" / "examples"
SPEC = yaml.safe_load(SPEC_PATH.read_text(encoding="utf-8"))


def validator_for(name: str) -> Draft202012Validator:
    schema = {"$ref": f"#/components/schemas/{name}", "components": SPEC["components"]}
    return Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)


def array_validator_for(name: str) -> Draft202012Validator:
    return Draft202012Validator({"type": "array", "items": {"$ref": f"#/components/schemas/{name}"},
                                 "components": SPEC["components"]},
                                format_checker=Draft202012Validator.FORMAT_CHECKER)


def errors_for(validator: Draft202012Validator, body) -> list[str]:
    return [f"{'/'.join(map(str, e.absolute_path)) or '<root>'}: {e.message}"
            for e in validator.iter_errors(body)]


def assert_valid(name: str, body, *, array: bool = False) -> None:
    v = array_validator_for(name) if array else validator_for(name)
    errs = errors_for(v, body)
    assert not errs, f"{name}{'[]' if array else ''} contract violations: {errs}"
