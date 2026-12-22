# contract/

`openapi.yaml` (OpenAPI 3.1, API version 1.1.0) is the single source of truth for
the JSON exchanged between `backend/` (FastAPI) and `app/` (Kotlin Compose
Multiplatform). `examples/*.json` are sample payloads that validate against it.
Example numbers are illustrative only; real eval numbers come from `evals/`.

## Conventions
- JSON keys are **snake_case** everywhere. Kotlin: `@SerialName("vendor_gstin") val vendorGstin`.
  Python: Pydantic/SQLModel field names are already snake_case; no aliases.
- Enums are lowercase snake_case strings (`needs_review`, `total_mismatch`).
- Money = JSON number rounded to 2 dp (Kotlin `Double`, Python `Decimal` -> float on output).
- `invoice_date` = `yyyy-mm-dd`; timestamps = ISO 8601 UTC with `Z`.
- Ids = UUID v4 strings.
- Nullable fields are always present with `null` (never omitted) in responses.
  Kotlin: declare `T? = null`; decode with `Json { ignoreUnknownKeys = true }`.
- PATCH: only keys present in `fields` change; an explicit `null` clears a field.
  Kotlin builds the PATCH body as a `JsonObject` (`buildJsonObject`) containing only
  the edited keys, so "absent" and "null" stay distinct.
- Every non-2xx body is `{"error": {"code", "message", "details?"}}`; switch on `code`, show `message`.

## How each side uses it
- **Backend**: Pydantic models mirror `components/schemas` 1:1 (same names). Override
  FastAPI's default 422/HTTPException handlers to emit the `Error` envelope. A test
  loads each `examples/*.json` into the matching model, and a test checks that every
  path+method in `openapi.yaml` exists in `app.openapi()`.
- **Frontend**: `@Serializable` data classes mirror the schemas; a commonTest decodes
  each `examples/*.json` (copied into test resources or embedded as strings).
- **Integration agents**: run `validate_contract.py`-style checks (openapi-spec-validator +
  jsonschema against `examples/`) and diff live backend responses against the schemas.

As built: the backend checks live in `backend/tests/contract/` (`test_examples.py`,
`test_routes_parity.py`, `test_live_responses.py`); the app embeds the examples in
`app/composeApp/src/commonTest/kotlin/com/invoiceai/ContractExamples.kt` (generated; regenerate
when an example changes) and decodes them in `DtoContractTest`.

`Issue.message` is a stable, technical string from the backend (contract keys, plain 2-dp numbers).
Clients may build their own display text from `Issue.code` + `Issue.field` + the invoice fields and
use `message` as the fallback; the app does this in `ui/components/IssueText.kt`.

Binary endpoints (no JSON example): `GET /invoices/{id}/file` (original upload) and
`GET /invoices/export.xlsx?status=` (Excel workbook, added in 1.1.0: sheets "Invoices" and
"Line items", `Content-Disposition: attachment; filename="invoices-YYYYMMDD.xlsx"`,
`X-Invoice-Count` header; column list in the operation description). Errors on both are the
usual JSON `Error` envelope.

Example ↔ schema map: `invoice_auto_approved.json`, `invoice_needs_review.json` → `Invoice`;
`invoice_list.json` → `Invoice[]`; `stats.json` → `Stats`;
`error_unsupported_file.json` → `Error`; `patch_request.json` → `InvoicePatch`.

## Versioning
- 1.1.0 (2026-12-22): added `GET /invoices/export.xlsx` (additive, MINOR); CORS also exposes
  `X-Invoice-Count`.
- `info.version` follows semver; `/health` returns it as `version`.
- Change the contract **first**, then code. Additive changes (new optional field,
  new endpoint, new enum value the client tolerates) bump MINOR; renaming/removing
  fields or changing types bumps MAJOR and needs both sides updated in the same change.
- Clients must ignore unknown JSON keys; the server must never omit a required key.
