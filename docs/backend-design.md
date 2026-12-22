# InvoiceAI — backend system design

Date: 2026-12-22 · Refines `docs/design.md` · Implements `contract/openapi.yaml` (v1.1.0 — adds `GET /invoices/export.xlsx`, §8.6)

This document is the build spec for `backend/` and `evals/`. A builder implements
directly from it. Where this doc and `contract/openapi.yaml` disagree, **the contract
wins** — raise it, do not silently diverge.

---

## 0. Decisions at a glance

| Topic | Decision |
|---|---|
| Runtime | Python 3.12, uv, FastAPI, **sync** handlers (`def`), uvicorn |
| Pipeline | LangGraph `StateGraph`: `prepare → extract ⟲(retry) → validate → route` |
| LLM | `LLMProvider` protocol; `GeminiProvider` (google-genai, vision, `response_schema`) and `FakeProvider` (deterministic) |
| Provider choice | `LLM_PROVIDER=auto` (default): Gemini if `GEMINI_API_KEY` set, else Fake. `fake` / `gemini` force it |
| PDF | First page rendered to PNG with pypdfium2 (scale 2.0 ≈ 144 dpi) |
| Money | `Decimal` internally, quantized 2 dp ROUND_HALF_UP, serialised as JSON number |
| Storage | SQLite via SQLModel, one `invoice` table, JSON columns; files on disk under `UPLOAD_DIR/yyyy/mm/{id}.{ext}` |
| Errors | Every non-2xx is `{"error":{"code","message","details"}}` |
| Evals | 20 synthetic invoices (Pillow, seeded), ground truth JSON, `run_evals.py` → `evals/results.json` + `results.md`; `/stats` reads `results.json` |
| Honesty | Only full-dataset real-provider runs write `results.json`; fake runs write `results.fake.*`, partial runs `results.partial.*`, so the dashboard never shows fake or partial accuracy |
| Failure | Retries exhausted / non-retryable LLM error → 502 `extraction_failed`, nothing stored (contract) |
| Excel export | `GET /invoices/export.xlsx?status=` built in memory with openpyxl (`services/export_service.py`, B1), §8.6 |

---

## 1. Pinned versions

Checked on PyPI JSON API on **2026-12-22** (latest stable at that date). Gemini model
id checked via web search on 2026-12-22: the newest Flash in the Gemini API changelog
(Oct 2026) is `gemini-3.8-flash`; Google also serves the alias `gemini-flash-latest`.

| Package | Version | Use |
|---|---|---|
| fastapi | 0.168.4 | HTTP API |
| uvicorn | 0.58.0 | ASGI server |
| python-multipart | 0.0.37 | multipart upload parsing |
| pydantic | 2.14.4 | schemas |
| pydantic-settings | 2.16.4 | env config |
| sqlmodel | 0.0.51 | ORM on SQLite |
| langgraph | 1.3.5 | agent graph |
| google-genai | 3.12.0 | Gemini SDK |
| pypdfium2 | 5.16.0 | PDF → PNG |
| pillow | 13.0.0 | image handling + eval generator |
| openpyxl | 3.1.5 | Excel export (`/invoices/export.xlsx`); latest stable on PyPI 2026-12-22 (3.2.0b1 is a pre-release — do not use); pulls `et-xmlfile` |
| httpx | 0.28.1 | TestClient (dev) — Starlette 1.11.2 (pulled by fastapi 0.168.4) declares `httpx>=0.27,<0.29` for its test client; 0.29.0 is outside that range (checked on PyPI 2026-12-22) |
| pytest | 9.2.0 | tests (dev) |
| jsonschema | 4.26.0 | contract tests (dev) |
| rfc3339-validator | 0.1.4 | makes jsonschema check `date-time` (dev) |
| pyyaml | 6.0.5 | load openapi.yaml (dev) |
| openapi-spec-validator | 0.9.0 | validate openapi.yaml itself (dev) |
| ruff | 0.17.8 | lint/format (dev) |

Default `GEMINI_MODEL=gemini-flash-latest` (never breaks when a dated model is
retired). For reproducible eval runs set `GEMINI_MODEL=gemini-3.8-flash`; `run_evals.py`
records the resolved `response.model_version` in `results.json`.

If `uv lock` reports a resolver conflict between two pins, relax only the
conflicting pin to `>=` the listed version and note it in the PR.

Note: google-genai 3.12.0 depends on **`httpx2`** (`httpx2>=2.0.0,<3`), not `httpx`
(PyPI, checked 2026-12-22). App code must never import `httpx`; `httpx` is a dev-only
dependency for Starlette's `TestClient`.

**Phase-0 gate (B1, before other builders run code):** after `uv sync`,
`uv run python -c "from fastapi.testclient import TestClient; from app.main import create_app"`
must succeed. If the TestClient import fails with httpx 0.28.1, try `starlette[full]`'s
declared test dependencies (per Starlette docs) and record the change here.

### `backend/pyproject.toml`

```toml
[project]
name = "invoiceai-backend"
version = "1.0.0"
description = "InvoiceAI backend: FastAPI + LangGraph + Gemini invoice extraction"
requires-python = ">=3.12"
dependencies = [
  "fastapi==0.168.4",
  "uvicorn==0.58.0",
  "python-multipart==0.0.37",
  "pydantic==2.14.4",
  "pydantic-settings==2.16.4",
  "sqlmodel==0.0.51",
  "langgraph==1.3.5",
  "google-genai==3.12.0",
  "pypdfium2==5.16.0",
  "pillow==13.0.0",
  "openpyxl==3.1.5",
]

[dependency-groups]
dev = [
  "httpx==0.28.1",
  "pytest==9.2.0",
  "jsonschema==4.26.0",
  "rfc3339-validator==0.1.4",
  "pyyaml==6.0.5",
  "openapi-spec-validator==0.9.0",
  "ruff==0.17.8",
]

[tool.uv]
package = false

[tool.pytest.ini_options]
testpaths = ["tests"]
pythonpath = ["."]
addopts = "-q"

[tool.ruff]
line-length = 100
target-version = "py312"
```

Commands (from `backend/`): `uv sync` · `uv run uvicorn app.main:app --reload --host 0.0.0.0 --port 8000`
· `uv run pytest` · `uv run ruff check .`
(`--host 0.0.0.0` lets a physical Android device on the LAN reach the server; the
emulator uses `10.0.2.2` → host loopback.)

---

## 2. Package layout

```
backend/
  pyproject.toml  uv.lock  .env.example  .gitignore   (data/, .env, .venv/)
  app/
    __init__.py
    main.py                 create_app(settings=None) -> FastAPI; module-level `app = create_app()`
    schemas.py              Pydantic models mirroring contract components 1:1
    errors.py               ApiError + exception handlers (Error envelope)
    core/
      __init__.py
      config.py             Settings (pydantic-settings), BACKEND_DIR, get_settings()
      money.py              to_decimal, q2, q3, fmt2
      timeutil.py           utcnow(), utc_today(), to_iso_z()
      exceptions.py         CorruptFileError, ExtractionFailedError, LLMError
    db/
      __init__.py
      models.py             InvoiceRow (SQLModel table)
      session.py            make_engine(settings), init_db(engine), get_session dependency
      repo.py               InvoiceRepo: add/get/list/update/all_for_stats
    services/
      __init__.py
      sniff.py              sniff_mime(data) -> str | None
      storage.py            FileStore: save(id, mime, data) -> rel_path; path_for(rel); sanitize_filename()
      invoice_service.py    InvoiceService: upload/list/get/patch/approve + row_to_invoice()
      stats_service.py      compute_stats(rows, evals_dir) -> Stats; load_latest_eval()
      export_service.py     build_workbook(invoices) -> bytes; export_filename(today) (§8.6)
    api/
      __init__.py
      deps.py               get_settings_dep, get_service (from app.state)
      routes/
        __init__.py
        health.py           GET /health
        invoices.py         POST/GET /invoices, GET /invoices/export.xlsx, GET/PATCH /invoices/{id}, POST /approve, GET /file
        stats.py            GET /stats
    llm/
      __init__.py
      base.py               LLMProvider Protocol, ExtractionRequest, ExtractionResult
      schema.py             ExtractionOutput (Pydantic) = Gemini response_schema
      prompts.py            EXTRACTION_PROMPT (text)
      gemini.py             GeminiProvider
      fake.py               FakeProvider (+ canned invoices)
      factory.py            make_provider(settings) -> LLMProvider
    graph/
      __init__.py
      state.py              InvoiceState TypedDict
      imaging.py            prepare_image(data, mime) -> PNG bytes (PDF page 1 via pypdfium2)
      normalize.py          normalize_output(raw: dict) -> (InvoiceFields, confidence, extraction_errors)
      nodes/
        __init__.py
        prepare.py          prepare_node
        extract.py          extract_node, after_extract (conditional edge fn)
        validate.py         validate_node
        route.py            route_node
      build.py              build_graph(...), InvoicePipeline, PipelineResult
    validation/
      __init__.py
      rules.py              one function per rule + validate_invoice()
  tests/
    conftest.py             settings/app/client fixtures, sample file factories
    unit/   test_money.py test_rules.py test_sniff.py test_storage.py test_normalize.py
            test_imaging.py test_fake_provider.py test_gemini_mapping.py test_stats_service.py
    graph/  test_pipeline.py
    api/    test_health.py test_upload.py test_list_get.py test_patch.py test_approve.py
            test_file.py test_stats.py test_errors.py test_cors.py test_export.py
    contract/ test_examples.py test_routes_parity.py test_live_responses.py
    evals/  test_metrics.py test_generator.py
evals/
  generate.py   metrics.py   run_evals.py   README.md
  data/         inv_001.png … inv_020.png, inv_001.json … inv_020.json  (committed)
  results.json  results.md                  (written by real-provider runs; committed)
  results.fake.json results.fake.md          (fake runs; git-ignored)
  results.partial.json results.partial.md    (--limit / --data runs; git-ignored)
```

`backend/data/` (DB + uploads) is git-ignored. Relative paths in settings resolve
against `BACKEND_DIR` (the `backend/` folder), **not** the process cwd.

---

## 3. Architecture

```mermaid
flowchart LR
  subgraph Client["Compose MP app (Android / Wasm)"]
    UI[Screens] --> K[Ktor client]
  end
  K -- "HTTP JSON / multipart" --> API
  subgraph Backend["backend/ (FastAPI)"]
    API[api/routes] --> SVC[services/InvoiceService]
    SVC --> SNIFF[services/sniff]
    SVC --> PIPE[graph/InvoicePipeline]
    SVC --> REPO[db/repo] --> DB[(SQLite invoiceai.db)]
    SVC --> FS[services/storage] --> DISK[(data/uploads)]
    API --> STATS[services/stats_service] --> REPO
    STATS --> RES[(evals/results.json)]
    PIPE --> G{{LangGraph}}
    G --> LLM[llm/LLMProvider]
    LLM --> GEM[GeminiProvider] --> GAPI[(Gemini API)]
    LLM --> FAKE[FakeProvider] --> GT[(evals/data/*.json)]
    G --> RULES[validation/rules]
  end
```

### Upload sequence

```mermaid
sequenceDiagram
  participant C as Client
  participant R as routes/invoices
  participant S as InvoiceService
  participant P as InvoicePipeline (LangGraph)
  participant L as LLMProvider
  participant F as FileStore
  participant D as Repo/SQLite
  C->>R: POST /invoices (multipart file)
  R->>S: upload(filename, bytes)
  S->>S: size check (413), empty (400), sniff magic bytes (415)
  S->>P: run(file_bytes, mime, file_name)
  P->>P: prepare: decode image / render PDF p1 → PNG (400 corrupt_file)
  loop up to LLM_MAX_ATTEMPTS
    P->>L: extract(ExtractionRequest)
    L-->>P: ExtractionResult(raw JSON) or LLMError
  end
  P->>P: normalize → validate rules → route
  P-->>S: PipelineResult (or ExtractionFailedError → 502)
  S->>F: save(id, mime, bytes)
  S->>D: insert InvoiceRow
  S-->>R: Invoice
  R-->>C: 201 Invoice + Location: /invoices/{id}
```

Nothing is persisted when the pipeline fails (no row, no file).

---

## 4. Shared foundation code (write these first — Phase 0)

These modules are the interfaces between builders. Implement them **exactly**.

### 4.1 `app/core/config.py`

```python
from functools import lru_cache
from pathlib import Path
from typing import Literal
from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

BACKEND_DIR = Path(__file__).resolve().parents[2]      # .../invoice-ai/backend
REPO_DIR = BACKEND_DIR.parent                          # .../invoice-ai
API_VERSION = "1.1.0"                                  # == contract info.version

class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=BACKEND_DIR / ".env", env_file_encoding="utf-8",
                                      extra="ignore")

    llm_provider: Literal["auto", "fake", "gemini"] = "auto"
    gemini_api_key: SecretStr | None = None
    gemini_model: str = "gemini-flash-latest"
    llm_max_attempts: int = Field(3, ge=1, le=5)
    llm_backoff_base_s: float = 1.0           # sleep base * 2**(attempt-1) before retry
    llm_timeout_s: float = 25.0               # per call; worst case 3×25 + 1 + 2 ≈ 78 s
    gemini_thinking_level: str = "low"      # "" = send no thinking config (see §5.8)
    fake_latency_ms: int = 50

    db_url: str = "sqlite:///data/invoiceai.db"   # relative sqlite path → BACKEND_DIR
    upload_dir: Path = Path("data/uploads")
    evals_dir: Path = REPO_DIR / "evals"
    cors_origins: str = "http://localhost:8080,http://127.0.0.1:8080"
    max_upload_mb: int = 10
    confidence_threshold: float = 0.7
    pdf_render_scale: float = 2.0
    max_image_side: int = 2048

    @field_validator("upload_dir", "evals_dir")
    @classmethod
    def _abs(cls, v: Path) -> Path:
        return v if v.is_absolute() else (BACKEND_DIR / v).resolve()

    @property
    def max_upload_bytes(self) -> int:
        return self.max_upload_mb * 1024 * 1024

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]

    @property
    def resolved_provider(self) -> Literal["fake", "gemini"]:
        if self.llm_provider == "auto":
            return "gemini" if self.gemini_api_key else "fake"
        return self.llm_provider

    @property
    def sqlalchemy_url(self) -> str:
        # make "sqlite:///relative.db" relative to BACKEND_DIR; leave absolute/":memory:" alone
        prefix = "sqlite:///"
        if self.db_url.startswith(prefix):
            p = self.db_url[len(prefix):]
            if p and p != ":memory:" and not Path(p).is_absolute():
                return prefix + (BACKEND_DIR / p).resolve().as_posix()
        return self.db_url

@lru_cache
def get_settings() -> Settings:
    return Settings()
```

`LLM_PROVIDER=gemini` with no key → `make_provider` raises `RuntimeError("GEMINI_API_KEY is required when LLM_PROVIDER=gemini")` at startup.

### 4.2 `backend/.env.example`

```dotenv
# auto = Gemini if GEMINI_API_KEY is set, else demo mode (FakeProvider)
LLM_PROVIDER=auto
# Get a free key at https://aistudio.google.com/apikey . Never commit a real key.
GEMINI_API_KEY=
# Alias tracks newest Flash; pin e.g. gemini-3.8-flash for reproducible evals
GEMINI_MODEL=gemini-flash-latest
LLM_MAX_ATTEMPTS=3
LLM_TIMEOUT_S=25
# Gemini thinking effort: low keeps latency/cost down and leaves room for the JSON. Empty = SDK default.
GEMINI_THINKING_LEVEL=low
FAKE_LATENCY_MS=50
# Relative paths are resolved against backend/
DB_URL=sqlite:///data/invoiceai.db
UPLOAD_DIR=data/uploads
# Comma separated. Use * only for demo mode (a warning is logged if * is used with Gemini).
CORS_ORIGINS=http://localhost:8080,http://127.0.0.1:8080
MAX_UPLOAD_MB=10
CONFIDENCE_THRESHOLD=0.7
```

### 4.3 `app/core/money.py`

```python
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
import re

TWO, THREE = Decimal("0.01"), Decimal("0.001")
TOLERANCE = Decimal("1.00")
_STRIP = re.compile(r"[^\d.\-]")          # removes ₹ Rs INR $ , spaces etc.

def to_decimal(v) -> Decimal | None:
    """float/int/str/Decimal -> Decimal; None/''/garbage -> None. Strings may carry
    currency symbols and thousands separators ('Rs. 1,18,000.50')."""
    if v is None or isinstance(v, bool):
        return None
    if isinstance(v, Decimal):
        return v
    if isinstance(v, (int, float)):
        return Decimal(str(v))
    s = _STRIP.sub("", str(v))
    if s in ("", "-", ".", "-."):
        return None
    try:
        return Decimal(s)
    except InvalidOperation:
        return None

def q2(d: Decimal | None) -> Decimal | None:
    return None if d is None else d.quantize(TWO, rounding=ROUND_HALF_UP)

def q3(d: Decimal | None) -> Decimal | None:
    return None if d is None else d.quantize(THREE, rounding=ROUND_HALF_UP)

def fmt2(d: Decimal | None) -> str:
    return "null" if d is None else f"{q2(d):.2f}"
```

### 4.4 `app/core/timeutil.py`

```python
from datetime import UTC, date, datetime

def utcnow() -> datetime:            # naive UTC, second precision (SQLite-friendly)
    return datetime.now(UTC).replace(tzinfo=None, microsecond=0)

def utc_today() -> date:
    return datetime.now(UTC).date()

def to_iso_z(dt: datetime | None) -> str | None:
    if dt is None:
        return None
    return dt.replace(tzinfo=None, microsecond=0).isoformat() + "Z"
```

### 4.5 `app/core/exceptions.py`

```python
class CorruptFileError(Exception):
    """Image/PDF could not be decoded."""

class LLMError(Exception):
    def __init__(self, message: str, *, retryable: bool):
        super().__init__(message)
        self.retryable = retryable

class ExtractionFailedError(Exception):
    def __init__(self, message: str, attempts: int):
        super().__init__(message)
        self.attempts = attempts
```

### 4.6 `app/schemas.py` (mirrors contract `components/schemas`, same names)

```python
from datetime import datetime
from decimal import Decimal
from typing import Annotated, Any, Literal
from pydantic import (AfterValidator, BaseModel, ConfigDict, Field, PlainSerializer,
                      model_validator)
from app.core.money import q2, q3
from app.core.timeutil import to_iso_z

Money = Annotated[Decimal, AfterValidator(q2),
                  PlainSerializer(float, return_type=float, when_used="json")]
NullableMoney = Annotated[Decimal | None, AfterValidator(q2),
                  PlainSerializer(lambda d: None if d is None else float(d),
                                  return_type=float | None, when_used="json")]
Quantity = Annotated[Decimal | None, AfterValidator(q3),
                  PlainSerializer(lambda d: None if d is None else float(d),
                                  return_type=float | None, when_used="json")]
UtcDateTime = Annotated[datetime, PlainSerializer(to_iso_z, return_type=str, when_used="json")]
NullableUtcDateTime = Annotated[datetime | None,
                  PlainSerializer(to_iso_z, return_type=str | None, when_used="json")]

InvoiceStatus = Literal["auto_approved", "needs_review", "approved"]
MimeType = Literal["image/png", "image/jpeg", "image/webp", "application/pdf"]
FieldKey = Literal["vendor_name", "vendor_gstin", "invoice_number", "invoice_date", "currency",
                   "line_items", "subtotal", "tax_total", "total"]
IssueCode = Literal["missing_field", "subtotal_mismatch", "total_mismatch", "line_amount_mismatch",
                    "invalid_gstin", "invalid_date", "future_date", "invalid_currency",
                    "low_confidence", "extraction_failed"]
ErrorCode = Literal["missing_file", "empty_file", "corrupt_file", "file_too_large",
                    "unsupported_file_type", "extraction_failed", "not_found", "file_missing",
                    "invalid_state", "validation_error", "internal_error"]
FIELD_KEYS: tuple[str, ...] = FieldKey.__args__
SCALAR_KEYS = tuple(k for k in FIELD_KEYS if k != "line_items")

class _Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")

class Issue(_Strict):
    field: str | None
    code: IssueCode
    message: str = Field(min_length=1)

class LineItem(_Strict):
    description: str | None = Field(default=None, max_length=500)
    quantity: Quantity = None
    unit_price: NullableMoney = None
    amount: NullableMoney = None

class InvoiceFields(_Strict):
    vendor_name: str | None = Field(default=None, max_length=300)
    vendor_gstin: str | None = Field(default=None, max_length=30)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = Field(default=None, max_length=40)
    currency: str | None = Field(default=None, max_length=10)
    line_items: list[LineItem] = Field(default_factory=list)
    subtotal: NullableMoney = None
    tax_total: NullableMoney = None
    total: NullableMoney = None

class InvoiceFieldsPatch(_Strict):
    vendor_name: str | None = Field(default=None, max_length=300)
    vendor_gstin: str | None = Field(default=None, max_length=30)
    invoice_number: str | None = Field(default=None, max_length=100)
    invoice_date: str | None = Field(default=None, max_length=40)
    currency: str | None = Field(default=None, max_length=10)
    line_items: list[LineItem] | None = None      # explicit null → 422 (contract: array only)
    subtotal: NullableMoney = None
    tax_total: NullableMoney = None
    total: NullableMoney = None

    @model_validator(mode="after")
    def _non_empty(self):
        if not self.model_fields_set:
            raise ValueError("fields must contain at least one key")
        if "line_items" in self.model_fields_set and self.line_items is None:
            raise ValueError("line_items must be an array, not null")
        return self

class InvoicePatch(_Strict):
    fields: InvoiceFieldsPatch

class Invoice(_Strict):
    id: str
    status: InvoiceStatus
    created_at: UtcDateTime
    updated_at: UtcDateTime
    approved_at: NullableUtcDateTime
    file_name: str
    mime_type: MimeType
    fields: InvoiceFields
    field_confidence: dict[FieldKey, Annotated[float, Field(ge=0, le=1)]]
    issues: list[Issue]
    model: str
    latency_ms: int = Field(ge=0)

class StatusCounts(_Strict):
    auto_approved: int = 0
    needs_review: int = 0
    approved: int = 0

class CurrencyTotal(_Strict):
    currency: str
    total: Money
    invoice_count: int

class EvalSummary(_Strict):
    run_at: UtcDateTime
    model: str
    invoice_count: int
    field_accuracy: float = Field(ge=0, le=1)
    line_item_f1: float = Field(ge=0, le=1)
    routing_accuracy: float = Field(ge=0, le=1)

class Stats(_Strict):
    invoice_count: int
    by_status: StatusCounts
    totals_by_currency: list[CurrencyTotal]
    avg_latency_ms: float | None
    latest_eval: EvalSummary | None

class Health(_Strict):
    status: Literal["ok"] = "ok"
    version: str
    demo_mode: bool
    model: str

class ErrorBody(_Strict):
    code: ErrorCode
    message: str = Field(min_length=1)
    details: dict[str, Any] | None = None

class Error(_Strict):
    error: ErrorBody
```

Notes: route handlers declare `response_model=Invoice` etc.; FastAPI serialises in JSON
mode so `Decimal` → number, datetimes → `...Z`. `EvalSummary.run_at` parses `"...Z"`
into an aware datetime; `to_iso_z` strips tz (value is already UTC).
`InvoiceFields` uses defaults only so normalisation code can build partial objects;
responses always dump every key (no `exclude_none`).

### 4.7 `app/llm/base.py`

```python
from dataclasses import dataclass
from typing import Any, Protocol, runtime_checkable

@dataclass(frozen=True)
class ExtractionRequest:
    image_png: bytes          # prepared page image (always PNG)
    original_bytes: bytes     # uploaded bytes (FakeProvider hashes these)
    mime_type: str            # original mime
    file_name: str
    sha256: str               # hex digest of original_bytes

@dataclass(frozen=True)
class ExtractionResult:
    data: dict[str, Any]      # JSON object shaped like llm/schema.py ExtractionOutput
    model: str                # model id actually used ("fake" for FakeProvider)

@runtime_checkable
class LLMProvider(Protocol):
    @property
    def model_id(self) -> str: ...            # configured id, shown by /health
    def extract(self, req: ExtractionRequest) -> ExtractionResult: ...
        # raises app.core.exceptions.LLMError(retryable=...)
```

### 4.8 `app/graph/state.py`

```python
from typing import Any, Literal, TypedDict
from app.schemas import InvoiceFields, Issue

class InvoiceState(TypedDict, total=False):
    # inputs (set by InvoicePipeline.run)
    file_bytes: bytes
    mime_type: str
    file_name: str
    sha256: str
    # prepare
    image_png: bytes
    # extract
    attempts: int                    # number of extract calls made so far
    raw_output: dict[str, Any] | None
    model: str
    error: str | None                # last LLM error message
    error_retryable: bool
    fields: InvoiceFields | None     # normalised
    field_confidence: dict[str, float]
    extraction_errors: list[str]     # field keys the model returned unusable values for
    # validate
    issues: list[Issue]
    # route
    status: Literal["auto_approved", "needs_review"]
```

### 4.9 `app/graph/build.py` public API (consumed by `InvoiceService`)

```python
@dataclass(frozen=True)
class PipelineResult:
    fields: InvoiceFields
    field_confidence: dict[str, float]
    extraction_errors: list[str]
    issues: list[Issue]
    status: Literal["auto_approved", "needs_review"]
    model: str
    attempts: int

class InvoicePipeline:
    def __init__(self, provider: LLMProvider, settings: Settings,
                 today_fn: Callable[[], date] = utc_today,
                 sleep_fn: Callable[[float], None] = time.sleep): ...
    def run(self, *, file_bytes: bytes, mime_type: str, file_name: str) -> PipelineResult:
        """Raises CorruptFileError (→400) or ExtractionFailedError (→502)."""
```

### 4.10 `app/validation/rules.py` public API

```python
def validate_invoice(fields: InvoiceFields, confidence: dict[str, float],
                     extraction_errors: list[str], *, today: date,
                     threshold: float = 0.7) -> list[Issue]: ...
def route_status(issues: list[Issue]) -> Literal["auto_approved", "needs_review"]:
    return "needs_review" if issues else "auto_approved"
```

---

## 5. LangGraph pipeline

```mermaid
flowchart TD
  S((START)) --> P[prepare]
  P --> E[extract]
  E -->|after_extract = 'validate'<br/>fields parsed| V[validate]
  E -->|after_extract = 'retry'<br/>retryable error and attempts < max| E
  E -->|after_extract = 'fail'<br/>non-retryable or attempts = max| X((END))
  V --> R[route]
  R --> X
```

`build_graph(provider, settings, today_fn, sleep_fn)`:

```python
g = StateGraph(InvoiceState)
g.add_node("prepare", partial(prepare_node, settings=settings))
g.add_node("extract", partial(extract_node, provider=provider, settings=settings, sleep_fn=sleep_fn))
g.add_node("validate", partial(validate_node, settings=settings, today_fn=today_fn))
g.add_node("route", route_node)
g.add_edge(START, "prepare")
g.add_edge("prepare", "extract")
g.add_conditional_edges("extract", partial(after_extract, max_attempts=settings.llm_max_attempts),
                        {"validate": "validate", "retry": "extract", "fail": END})
g.add_edge("validate", "route")
g.add_edge("route", END)
return g.compile()
```

`InvoicePipeline.__init__` compiles once and keeps it. `run()` builds the initial state
(`file_bytes, mime_type, file_name, sha256=hashlib.sha256(file_bytes).hexdigest(), attempts=0`),
calls `graph.invoke(state, config={"recursion_limit": 25})`, then:
if `state.get("fields") is None` → `raise ExtractionFailedError(state["error"] or "unknown", state["attempts"])`;
else return `PipelineResult(...)`. `CorruptFileError` from `prepare` propagates out of
`invoke` unchanged.

### 5.1 Nodes (each returns a partial state update dict)

| Node | Reads | Writes | Behaviour |
|---|---|---|---|
| `prepare_node` | file_bytes, mime_type | image_png | `imaging.prepare_image(...)`; raises `CorruptFileError` |
| `extract_node` | image_png, file_bytes, mime_type, file_name, sha256, attempts | attempts, raw_output, model, error, error_retryable, fields, field_confidence, extraction_errors | If `attempts > 0`: `sleep_fn(settings.llm_backoff_base_s * 2**(attempts-1))`. Call `provider.extract(req)`. On `LLMError e`: return `{attempts: n+1, error: str(e), error_retryable: e.retryable, fields: None}`. On success: `normalize_output(result.data)`; if that raises `OutputSchemaError` (not a JSON object / no recognisable keys) → treat as retryable error. Else return `{attempts: n+1, raw_output, model: result.model, error: None, fields, field_confidence, extraction_errors}` |
| `after_extract` | fields, error_retryable, attempts | — | `"validate"` if `fields is not None`; `"retry"` if `error_retryable and attempts < max_attempts`; else `"fail"` |
| `validate_node` | fields, field_confidence, extraction_errors | issues | `validate_invoice(..., today=today_fn(), threshold=settings.confidence_threshold)` |
| `route_node` | issues | status | `route_status(issues)` |

### 5.2 Retry policy

- Max `LLM_MAX_ATTEMPTS` (default 3) **total** calls; backoff 1 s, 2 s before attempts 2, 3.
- Retryable: Gemini `APIError` with code 408/429/500/502/503/504; **any other exception**
  raised by the SDK call (network/timeout errors surface as `httpx2.*`, `TimeoutError`,
  `ConnectionError`, …); empty `response.text`; text that is not valid JSON or whose top
  level is not a JSON object; `OutputSchemaError` from the normaliser.
- Not retryable: 400 (bad request / safety block), 401, 403, 404 (unknown model).
- After exhaustion → `ExtractionFailedError` → HTTP 502 `extraction_failed`,
  `details={"attempts": n, "reason": "<last error>"}` (no API key in messages).
- Per-field unusable values (e.g. `"total": "abc"`) are **not** retried: field → null,
  key added to `extraction_errors`, validation emits `extraction_failed` for it. This
  path is reachable with Gemini because `GeminiProvider` only requires a JSON **object**
  and passes the raw dict to `normalize_output` (it does not validate against
  `ExtractionOutput`; that model is used only as `response_schema`, §5.8).
- Worst-case wall time with defaults: 3 × `LLM_TIMEOUT_S` (25 s) + 1 s + 2 s ≈ 78 s
  (+ prepare) — clients use a 120 s upload timeout (architecture §7.1).

### 5.3 Image preparation — `app/graph/imaging.py`

```python
def prepare_image(data: bytes, mime: str, *, pdf_scale: float = 2.0, max_side: int = 2048) -> bytes:
    """Return PNG bytes of the page to send to the model. Raises CorruptFileError."""
```

- PDF: `pdf = pypdfium2.PdfDocument(data)` (wrap any exception → `CorruptFileError`);
  `len(pdf) == 0` → corrupt; `page = pdf[0]`; `pil = page.render(scale=pdf_scale).to_pil()`;
  close page and pdf in `finally`.
- Image: module level `Image.MAX_IMAGE_PIXELS = 50_000_000`. Inside `prepare_image`, wrap
  open/load in `with warnings.catch_warnings(): warnings.simplefilter("error", Image.DecompressionBombWarning)`
  so images above the limit raise instead of only warning. `Image.open(BytesIO(data))`,
  `img.load()` (wrap `UnidentifiedImageError`, `OSError`, `Image.DecompressionBombError`,
  `Image.DecompressionBombWarning` → corrupt); `ImageOps.exif_transpose`.
- Both: convert to `RGB`; if `max(w, h) > max_side` → `thumbnail((max_side, max_side), LANCZOS)`;
  save PNG to bytes (`optimize=False`).

### 5.4 Normaliser — `app/graph/normalize.py`

```python
class OutputSchemaError(Exception): ...
def normalize_output(raw: dict) -> tuple[InvoiceFields, dict[str, float], list[str]]: ...
def normalize_scalar(key: str, value: Any) -> Any: ...
```

`normalize_scalar(key, value)` applies rules 2–5 below to **one** scalar key and is
used by PATCH (§8.3) so human edits get the same cleanup as extraction:
- `vendor_name`, `invoice_number`: rule 2 (str, strip, collapse whitespace, `""` → None, truncate).
- `vendor_gstin`: rule 3 (upper, remove spaces and `-`, `""` → None).
- `currency`: rule 4 (strip+upper, symbol map, `""` → None).
- `invoice_date`: rule 5 (ISO kept, known formats → ISO, else raw text kept).
- Money keys (`subtotal`, `tax_total`, `total`), `None`, and any other key: returned unchanged
  (PATCH money is already a number validated by Pydantic).

Rules (in order):
1. `raw` not a dict, or none of the 9 field keys present → `OutputSchemaError`.
   (Values may have any JSON type: `raw` comes straight from `json.loads`, not from a
   validated model.)
2. Strings (`vendor_name`, `invoice_number`, `description`): `str(v)`, strip, collapse
   internal whitespace to one space, `""` → None; truncate to schema `max_length`.
3. `vendor_gstin`: uppercase, remove spaces and `-`; `""` → None. (Format is *not* fixed here.)
4. `currency`: strip+upper; map `{"RS","RS.","₹","INR.","RUPEES","RUPEE"}→"INR"`,
   `"$"→"USD"`, `"€"→"EUR"`, `"£"→"GBP"`. Left as-is otherwise (validation decides).
5. `invoice_date`: keep if matches `^\d{4}-\d{2}-\d{2}$`; else try `strptime` with
   `["%d/%m/%Y","%d-%m-%Y","%d.%m.%Y","%d/%m/%y","%d %b %Y","%d %B %Y","%d-%b-%Y","%b %d, %Y","%B %d, %Y","%Y/%m/%d"]`
   (day-first: Indian convention) and emit `isoformat()`; if none parse keep the raw
   text (→ `invalid_date`).
6. Money (`subtotal`, `tax_total`, `total`, `unit_price`, `amount`) via `to_decimal`;
   a non-null raw value that yields None → field None + record key in
   `extraction_errors` (line items record `"line_items[i].amount"` etc.). `quantity` same, q3.
7. `line_items`: missing/None → `[]`; not a list → `[]` + `"line_items"` in extraction_errors;
   an element that is not an object is dropped and `"line_items"` recorded (once); drop items
   whose four values are all None.
8. Confidence: `raw.get("confidence")` if it is a dict, else `{}`; keep known keys only; floats clamped to
   [0, 1], rounded to 2 dp; non-numeric dropped. Missing key = not scored.

### 5.5 How confidence is produced

The model returns a `confidence` object alongside the fields in the **same structured
response** (see schema below). The prompt defines what each level means so the numbers
are comparable across invoices. The server never invents confidence; it only clamps
and drops values. PATCHed keys are set to 1.0 (human-verified). `low_confidence` is
raised only for fields whose value is non-null (a null required field already gets
`missing_field`; a null `vendor_gstin` on a non-GST invoice is not an issue).

### 5.6 Structured output schema — `app/llm/schema.py`

Passed to Gemini as `response_schema=ExtractionOutput` (google-genai converts Pydantic
models; `X | None` becomes `nullable: true`). Money is `float` here (Gemini schemas have
no decimal); conversion to `Decimal` happens in the normaliser.

```python
from pydantic import BaseModel, Field

class LineItemOut(BaseModel):
    description: str | None
    quantity: float | None
    unit_price: float | None
    amount: float | None

class ConfidenceOut(BaseModel):
    vendor_name: float
    vendor_gstin: float
    invoice_number: float
    invoice_date: float
    currency: float
    line_items: float
    subtotal: float
    tax_total: float
    total: float

class ExtractionOutput(BaseModel):
    vendor_name: str | None
    vendor_gstin: str | None
    invoice_number: str | None
    invoice_date: str | None = Field(description="yyyy-mm-dd")
    currency: str | None = Field(description="ISO 4217, e.g. INR")
    line_items: list[LineItemOut]
    subtotal: float | None
    tax_total: float | None
    total: float | None
    confidence: ConfidenceOut
```

Equivalent JSON schema (for reference / if a builder must pass a dict via
`response_json_schema`):

```json
{
  "type": "object",
  "properties": {
    "vendor_name": {"type": ["string", "null"]},
    "vendor_gstin": {"type": ["string", "null"]},
    "invoice_number": {"type": ["string", "null"]},
    "invoice_date": {"type": ["string", "null"], "description": "yyyy-mm-dd"},
    "currency": {"type": ["string", "null"], "description": "ISO 4217, e.g. INR"},
    "line_items": {"type": "array", "items": {"type": "object", "properties": {
        "description": {"type": ["string", "null"]},
        "quantity": {"type": ["number", "null"]},
        "unit_price": {"type": ["number", "null"]},
        "amount": {"type": ["number", "null"]}},
      "required": ["description", "quantity", "unit_price", "amount"]}},
    "subtotal": {"type": ["number", "null"]},
    "tax_total": {"type": ["number", "null"]},
    "total": {"type": ["number", "null"]},
    "confidence": {"type": "object", "properties": {
        "vendor_name": {"type": "number"}, "vendor_gstin": {"type": "number"},
        "invoice_number": {"type": "number"}, "invoice_date": {"type": "number"},
        "currency": {"type": "number"}, "line_items": {"type": "number"},
        "subtotal": {"type": "number"}, "tax_total": {"type": "number"},
        "total": {"type": "number"}},
      "required": ["vendor_name","vendor_gstin","invoice_number","invoice_date","currency",
                   "line_items","subtotal","tax_total","total"]}
  },
  "required": ["vendor_name","vendor_gstin","invoice_number","invoice_date","currency",
               "line_items","subtotal","tax_total","total","confidence"]
}
```

### 5.7 Extraction prompt — `app/llm/prompts.py`

```python
EXTRACTION_PROMPT = """\
You are an invoice data extraction engine. The image is one page of a business invoice
(often Indian, possibly with GST). Read it carefully and return ONLY a JSON object that
matches the provided schema.

Extraction rules
- Copy values exactly as printed. Do NOT calculate, correct, or "fix" any number, even if
  the arithmetic on the invoice looks wrong. Downstream code checks the math.
- vendor_name: the seller / supplier issuing the invoice (not the buyer / "Bill To").
- vendor_gstin: the SELLER's 15-character GSTIN, uppercase, no spaces. If only a buyer
  GSTIN is printed, or there is no GSTIN, return null.
- invoice_number: as printed, including prefixes like "INV-" or "BOS/24-25/".
- invoice_date: convert to yyyy-mm-dd. Indian invoices use day-first dates
  (05/03/2026 = 5 March 2026). If you cannot determine it, return the text as printed.
- currency: ISO 4217 code. "₹", "Rs", "Rs.", "INR" or an Indian GSTIN -> "INR".
  "$" -> "USD" unless the invoice says otherwise.
- line_items: one entry per billed row, in printed order. quantity = units, unit_price =
  price per unit, amount = the row total as printed. Do not include tax, discount,
  shipping or subtotal rows as line items.
- subtotal: the pre-tax total as printed ("Sub Total", "Taxable Value").
- tax_total: the sum of all tax amounts printed (CGST + SGST, or IGST, or VAT/Tax).
  Null if no tax is shown.
- total: the final payable amount ("Grand Total", "Total", "Amount Due").
- Numbers are plain JSON numbers without currency symbols or thousands separators
  (1,18,000.50 -> 118000.5).
- Use null for anything that is not present or not readable. Never guess a value.

Confidence
For every field return a confidence between 0 and 1 in "confidence":
- 0.95-1.00: printed clearly and you are certain of every character.
- 0.80-0.94: readable but slightly blurred, small, or needed interpretation (e.g. date format).
- 0.50-0.79: partly illegible, ambiguous, or you chose between candidates.
- 0.00-0.49: not found or essentially a guess (use null for the value if not found).
For line_items give one confidence for the whole table.
"""
```

The image Part comes **before** the prompt text in `contents`.

### 5.8 `GeminiProvider` — `app/llm/gemini.py`

```python
import json
from google import genai
from google.genai import types, errors as genai_errors

RETRYABLE = {408, 429, 500, 502, 503, 504}

def _thinking_config(level: str) -> types.ThinkingConfig | None:
    if not level:
        return None
    try:
        return types.ThinkingConfig(thinking_level=level)      # Gemini 3.x models
    except Exception:                                          # older SDK type without the field
        return types.ThinkingConfig(thinking_budget=512)

class GeminiProvider:
    def __init__(self, api_key: str, model: str, timeout_s: float, thinking_level: str = "low"):
        self._client = genai.Client(api_key=api_key,
                                    http_options=types.HttpOptions(timeout=int(timeout_s * 1000)))
        self._model = model
        self._thinking = _thinking_config(thinking_level)

    @property
    def model_id(self) -> str:
        return self._model

    def extract(self, req: ExtractionRequest) -> ExtractionResult:
        try:
            resp = self._client.models.generate_content(
                model=self._model,
                contents=[types.Part.from_bytes(data=req.image_png, mime_type="image/png"),
                          EXTRACTION_PROMPT],
                config=types.GenerateContentConfig(
                    temperature=0.0,
                    response_mime_type="application/json",
                    response_schema=ExtractionOutput,     # guides the model only
                    max_output_tokens=8192,               # thinking tokens count against this
                    thinking_config=self._thinking,
                ),
            )
        except genai_errors.APIError as e:
            raise LLMError(f"Gemini API error {e.code}", retryable=e.code in RETRYABLE) from e
        except Exception as e:                            # network/timeout (httpx2.*, TimeoutError, ...)
            raise LLMError(f"Gemini call failed: {type(e).__name__}", retryable=True) from e
        text = resp.text
        if not text:
            raise LLMError("Gemini returned an empty response", retryable=True)
        try:
            data = json.loads(text)
        except ValueError as e:
            raise LLMError("Gemini output is not valid JSON", retryable=True) from e
        if not isinstance(data, dict):
            raise LLMError("Gemini output is not a JSON object", retryable=True)
        return ExtractionResult(data=data,                # raw dict → normalize_output (§5.4)
                                model=getattr(resp, "model_version", None) or self._model)
```

Parse `resp.text` ourselves with `json.loads` (not `resp.parsed`, not
`ExtractionOutput.model_validate_json`) so a single bad value (e.g. `"total": "abc"`)
becomes a per-field `extraction_failed` issue instead of a retry → 502. `ExtractionOutput`
is used **only** as `response_schema`. No `httpx` import in app code (the SDK uses
`httpx2`). Never log or put the API key in messages.

Thinking: thinking tokens count against `max_output_tokens`, so the budget is raised to
8192 and thinking is kept `low` (`GEMINI_THINKING_LEVEL`, default `low`; empty string =
no thinking config). google-genai 3.x `ThinkingConfig` accepts `thinking_level` for
Gemini 3.x models; `thinking_budget=512` is the fallback for an SDK/model that lacks
it. If the model answers 400 because of the thinking config, set
`GEMINI_THINKING_LEVEL=` (empty) and note it in the README. If the installed SDK rejects
another kwarg, check the google-genai 3.12 reference and adapt; keep the behaviour above.

`test_gemini_mapping.py` (monkeypatched client, no network) covers: `APIError` 429/503 →
retryable, 400/401/403/404 → not retryable; a client raising `ConnectionError` or
`TimeoutError` → `LLMError(retryable=True)`; empty text, invalid JSON, a JSON array →
retryable; `{"total": "abc", ...}` → returns the dict unchanged (normaliser handles it).

### 5.9 `FakeProvider` — `app/llm/fake.py`

```python
class FakeProvider:
    def __init__(self, evals_data_dir: Path, latency_ms: int = 50,
                 sleep_fn: Callable[[float], None] = time.sleep): ...
    model_id = "fake"   # property
    def extract(self, req: ExtractionRequest) -> ExtractionResult: ...
```

Behaviour (deterministic; same input → same output):
1. `sleep_fn(latency_ms / 1000)` (tests pass `latency_ms=0`).
2. Lazily (first call) build an index from `evals_data_dir/*.json` ground-truth files:
   for each `gt`, read the image file named in `gt["file"]` and map
   `sha256(image bytes) → gt` and `Path(gt["file"]).stem.lower() → gt`. Missing dir → empty index.
3. Lookup: `req.sha256` first, then `Path(req.file_name).stem.lower()`.
   - Hit: `data = gt["fields"]` (deep copy) plus `confidence` = for each key
     `0.90 + (int(sha256(f"{gt['id']}:{key}").hexdigest()[:4], 16) % 10) / 100`
     (0.90–0.99, deterministic). Truth is what is *printed*, so the 5 bad invoices still
     fail validation and land in review.
   - Miss: pick `CANNED[int(req.sha256[:8], 16) % 3]` (deep copy).
4. Return `ExtractionResult(data=data, model="fake")`.

Canned invoices (dates are in the past; amounts consistent unless stated). #0 and #2
mirror the contract examples **exactly** so demo screenshots, FE previews and fixtures
match what demo mode returns. Canned `data` includes the `confidence` map shown.

| # | Mirrors | Vendor / GSTIN / No. / Date | Currency | Lines | Sub / Tax / Total | Confidence | Outcome |
|---|---|---|---|---|---|---|---|
| 0 | `contract/examples/invoice_auto_approved.json` (`fields` + `field_confidence` verbatim) | Sharma Traders Pvt Ltd / `27AAPFU0939F1ZV` / `ST/2026/1042` / `2026-12-15` | INR | A4 copier paper (ream) ×10 @ 500 = 5000; Toner cartridge 88A ×2 @ 1250 = 2500 | 7500 / 1350 / 8850 | vendor_name 0.98, vendor_gstin 0.95, invoice_number 0.97, invoice_date 0.96, currency 0.99, line_items 0.93, subtotal 0.97, tax_total 0.95, total 0.98 | auto_approved |
| 1 | — | Northwind Cloud LLC / null / `NW-INV-88213` / `2026-12-01` | USD | Pro plan seat ×5 @ 24 = 120; Support add-on ×1 @ 30 = 30 | 150 / 0 / 150 | all nine keys 0.93 | auto_approved |
| 2 | `contract/examples/invoice_needs_review.json` (`fields` + `field_confidence` verbatim) | Blue Ocean Supplies / `29AABCB1234C1Z5` / `BOS-0087` / `2026-12-01` | INR | Office chair ×3 @ 400 = 1200; Desk lamp ×1 @ 800 = 800 | 2000 / 360 / **2630** | vendor_name 0.94, vendor_gstin 0.55, invoice_number 0.9, invoice_date 0.92, currency 0.99, line_items 0.88, subtotal 0.91, tax_total 0.9, total 0.86 | needs_review: total_mismatch + low_confidence(vendor_gstin) — same two issues as the example |

`test_fake_provider.py` asserts canned #0 and #2 produce `fields`, `field_confidence`
and `issues` equal to the two example files (ignoring id/timestamps/file/latency).

`make_provider(settings)` in `llm/factory.py`: `"fake"` → `FakeProvider(settings.evals_dir / "data", settings.fake_latency_ms)`;
`"gemini"` → `GeminiProvider(settings.gemini_api_key.get_secret_value(), settings.gemini_model, settings.llm_timeout_s, settings.gemini_thinking_level)`.

---

## 6. Validation rules — `app/validation/rules.py`

All amounts are `Decimal`. `TOL = Decimal("1.00")`; a mismatch means `abs(diff) > TOL`
(strictly greater). Messages use `fmt2`. Every rule returns `list[Issue]`. Severity is
documentation for UI ordering only (not in the contract): **every** issue routes the
invoice to `needs_review`.

| # | Function | Issue code | Field | Severity | Condition / message template |
|---|---|---|---|---|---|
| 1 | `check_extraction_errors(errors: list[str])` | `extraction_failed` | the key | error | one per entry: `"Model returned an unreadable value for {key}"` |
| 2 | `check_required(f: InvoiceFields)` | `missing_field` | key | error | each of `vendor_name, invoice_number, invoice_date, currency, total` that is None or blank: `"{key} is required but missing"`; `line_items == []` → field `"line_items"`: `"At least one line item is required"`; for each line item `i` whose `amount` is None (and `line_items[i].amount` is not already in `extraction_errors`) → field `"line_items[{i}].amount"`: `"Line {i+1}: amount is required but missing"` |
| 3 | `check_line_amounts(f)` | `line_amount_mismatch` | `line_items[i].amount` | error | for each item with quantity, unit_price, amount all non-null and `abs(q*p - a) > TOL`: `"Line {i+1}: quantity ({q}) x unit_price ({p}) = {q*p}, but amount is {a}"` |
| 4 | `check_subtotal(f)` | `subtotal_mismatch` | `subtotal` | error | if subtotal non-null, ≥1 line item and every amount non-null: `s = sum(amounts)`; `abs(s - subtotal) > TOL` → `"Sum of line amounts is {s}, but subtotal is {subtotal}"` |
| 5 | `check_total(f)` | `total_mismatch` | `total` | error | if total non-null and subtotal non-null: `exp = subtotal + (tax_total or 0)`; `abs(exp - total) > TOL` → `"subtotal ({subtotal}) + tax_total ({tax}) = {exp}, but total is {total}"` (exact format of contract example). If total non-null, subtotal **null**, ≥1 line item and every line amount non-null: `exp = sum(amounts) + (tax_total or 0)`; mismatch → `"sum of line amounts ({s}) + tax_total ({tax}) = {exp}, but total is {total}"` |
| 6 | `check_gstin(f)` | `invalid_gstin` | `vendor_gstin` | error | non-blank and not `GSTIN_RE.fullmatch` → `"GSTIN '{v}' does not match the 15-character GSTIN format"` |
| 7 | `check_date(f, today: date)` | `invalid_date` / `future_date` | `invoice_date` | error / warning | non-null: must `fullmatch(r"\d{4}-\d{2}-\d{2}")` and `date.fromisoformat` succeed, else invalid_date `"invoice_date '{v}' is not a valid yyyy-mm-dd date"`; if `d > today` → future_date `"invoice_date {d} is after today ({today})"` |
| 8 | `check_currency(f)` | `invalid_currency` | `currency` | warning | non-null and not `fullmatch(r"[A-Z]{3}")` → `"currency '{v}' is not a 3-letter ISO 4217 code"` |
| 9 | `check_confidence(f, conf: dict[str, float], threshold: float)` | `low_confidence` | key | warning | for each key in `FIELD_KEYS` order with `conf[key] < threshold` and value non-null (`line_items` non-empty): `"Model confidence for {key} is {c:.2f} (threshold {threshold:.2f})"` |

```python
GSTIN_RE = re.compile(r"^\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")

def validate_invoice(fields, confidence, extraction_errors, *, today, threshold=0.7) -> list[Issue]:
    return [*check_extraction_errors(extraction_errors), *check_required(fields),
            *check_line_amounts(fields), *check_subtotal(fields), *check_total(fields),
            *check_gstin(fields), *check_date(fields, today), *check_currency(fields),
            *check_confidence(fields, confidence, threshold)]
```

Issue order is deterministic (rule order above, then field order / line index).
Quantity is displayed with `format(q.normalize(), "f")` (e.g. `3`, `2.5`).

**Routing rule:** `status = "needs_review" if issues else "auto_approved"` (upload).
**Re-validation on PATCH** (service, not graph): recompute issues with
`validate_invoice`; if issues → `needs_review`; else status unchanged.

---

## 7. Database and file storage

### 7.1 `app/db/models.py`

```python
class InvoiceRow(SQLModel, table=True):
    __tablename__ = "invoice"
    id: str = Field(primary_key=True, max_length=36)                 # uuid4 str
    status: str = Field(index=True, max_length=20)
    created_at: datetime = Field(index=True)                         # naive UTC
    updated_at: datetime
    approved_at: datetime | None = None
    file_name: str = Field(max_length=255)
    mime_type: str = Field(max_length=40)
    file_path: str = Field(max_length=255)                           # relative to UPLOAD_DIR, posix
    file_size: int
    file_sha256: str = Field(index=True, max_length=64)
    fields: dict = Field(sa_column=Column(JSON, nullable=False))     # InvoiceFields.model_dump(mode="json")
    field_confidence: dict = Field(sa_column=Column(JSON, nullable=False))
    issues: list = Field(sa_column=Column(JSON, nullable=False))      # [Issue.model_dump()]
    extraction_errors: list = Field(sa_column=Column(JSON, nullable=False))
    model: str = Field(max_length=100)
    latency_ms: int
```

Composite index: `Index("ix_invoice_status_created", "status", "created_at")` via
`__table_args__`. JSON columns are always **reassigned** with new objects (never mutated
in place) so SQLAlchemy detects changes. Money in JSON is stored as float (2 dp) and
re-parsed through `InvoiceFields.model_validate` (→ Decimal, q2) on read.

### 7.2 `app/db/session.py`

`make_engine(settings)`: create parent dir of the sqlite file;
`create_engine(settings.sqlalchemy_url, connect_args={"check_same_thread": False})`;
on `connect` event run `PRAGMA journal_mode=WAL` and `PRAGMA foreign_keys=ON`.
`init_db(engine)`: `SQLModel.metadata.create_all(engine)` (no migrations in v1).

### 7.3 `app/db/repo.py`

```python
class InvoiceRepo:
    def __init__(self, engine): ...
    def add(self, row: InvoiceRow) -> InvoiceRow
    def get(self, id: str) -> InvoiceRow | None
    def list(self, status: str | None, limit: int, offset: int) -> list[InvoiceRow]
        # ORDER BY created_at DESC, id DESC
    def save(self, row: InvoiceRow) -> InvoiceRow       # merge + commit + refresh
    def all(self) -> list[InvoiceRow]                   # for stats (small data)
    def list_all(self, status: str | None) -> list[InvoiceRow]
        # export: no limit; same ORDER BY created_at DESC, id DESC
```
Each method opens its own `Session(engine)`; `expire_on_commit=False`.

### 7.4 File storage — `app/services/storage.py`

- Path scheme: `UPLOAD_DIR/{yyyy}/{mm}/{id}.{ext}` with `ext ∈ {png, jpg, webp, pdf}`
  from the sniffed mime; `file_path` stores `"{yyyy}/{mm}/{id}.{ext}"`.
- `save(id, mime, data, now) -> str`: mkdir parents, write to `*.tmp` then `os.replace`.
- `path_for(rel) -> Path`: `(UPLOAD_DIR / rel).resolve()`; must stay inside `UPLOAD_DIR`
  (else treat as missing).
- `sanitize_filename(name: str | None, ext: str) -> str`: take basename after `/` and `\`,
  remove control chars, replace anything not `[A-Za-z0-9._ -]` with `_`, collapse `_`,
  strip leading dots/spaces, max 200 chars; empty → `f"upload.{ext}"`.

### 7.5 Magic-byte sniffing — `app/services/sniff.py`

```python
def sniff_mime(data: bytes) -> str | None:
    if data.startswith(b"\x89PNG\r\n\x1a\n"): return "image/png"
    if data.startswith(b"\xff\xd8\xff"): return "image/jpeg"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP": return "image/webp"
    if data[:1024].lstrip().startswith(b"%PDF-") or b"%PDF-" in data[:1024]: return "application/pdf"
    return None
```
The declared Content-Type is ignored; the sniffed mime is what gets stored.

---

## 8. API layer

### 8.1 App factory — `app/main.py`

```python
def create_app(settings: Settings | None = None, *, provider: LLMProvider | None = None,
               today_fn=utc_today) -> FastAPI:
    settings = settings or get_settings()
    provider = provider or make_provider(settings)
    engine = make_engine(settings); init_db(engine)
    settings.upload_dir.mkdir(parents=True, exist_ok=True)
    app = FastAPI(title="InvoiceAI API", version=API_VERSION)
    app.state.settings = settings
    app.state.provider = provider
    app.state.service = InvoiceService(settings, InvoiceRepo(engine), FileStore(settings.upload_dir),
                                       InvoicePipeline(provider, settings, today_fn=today_fn),
                                       today_fn=today_fn)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    # 1) catch-all FIRST so it ends up INSIDE CORSMiddleware (Starlette: last added = outermost)
    @app.middleware("http")
    async def catch_unhandled(request, call_next):
        try:
            return await call_next(request)
        except Exception:
            logging.getLogger("app").exception("unhandled error on %s %s", request.method, request.url.path)
            return JSONResponse(status_code=500, content=_body("internal_error", "Internal server error"))
    # 2) CORS second → outermost user middleware, so 500 envelopes also get CORS headers
    origins = settings.cors_origin_list
    if "*" in origins and settings.resolved_provider != "fake":
        logging.getLogger("app").warning("CORS_ORIGINS='*' with a real LLM provider; restrict it to your web origin")
    app.add_middleware(CORSMiddleware,
        allow_origins=["*"] if "*" in origins else origins,
        allow_methods=["GET", "POST", "PATCH", "OPTIONS"],
        allow_headers=["Content-Type"],
        expose_headers=["Location", "Content-Disposition", "X-Invoice-Count"],
        allow_credentials=False)
    register_error_handlers(app)
    app.include_router(health.router); app.include_router(invoices.router); app.include_router(stats.router)
    # inside routes/invoices.py the export route is declared BEFORE "/invoices/{id}" (§8.3)
    return app

app = create_app()
```

Tests always call `create_app(test_settings, provider=FakeProvider(..., latency_ms=0))`.

Why the catch-all middleware: the `Exception` handler registered on the app runs in
Starlette's `ServerErrorMiddleware`, which sits **outside** `CORSMiddleware`; its 500
response would have no `Access-Control-Allow-Origin`, so the browser hides it and the web
client shows a network error instead of "Something went wrong". `test_cors.py` includes a
route-level failure (provider/service monkeypatched to raise `RuntimeError`) and asserts the
500 envelope **and** `access-control-allow-origin: http://localhost:8080`. The registered
`Exception` handler stays as a last-resort fallback.

### 8.2 Error envelope — `app/errors.py`

```python
class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str, details: dict | None = None): ...

def _body(code, message, details=None) -> dict:
    return {"error": {"code": code, "message": message, "details": details}}
```

Handlers registered by `register_error_handlers(app)`:

| Exception | Status | code | details |
|---|---|---|---|
| `ApiError` | its status | its code | its details |
| `RequestValidationError` | 422 | `validation_error` | `{"errors": jsonable_encoder(exc.errors(), exclude={"input","ctx","url"})}` — message `"Request validation failed"`. Each entry is `{"loc": [...], "msg": "...", "type": "..."}`. **Exception:** for `POST /invoices`, if any error has `loc[:2] == ("body", "file")` (the `file` part was sent as a plain text field, not a file) → 400 `missing_file` "Multipart part 'file' is required" |
| `StarletteHTTPException` 404 | 404 | `not_found` | `{"path": request.url.path}` |
| `StarletteHTTPException` 405 | 405 | `validation_error` | `{"method": request.method}` |
| other `StarletteHTTPException` | its status | `internal_error` if ≥500 else `validation_error` | null |
| `Exception` | 500 | `internal_error` | null; log traceback with `logging.exception` |

Domain exceptions are converted in the service/route: `CorruptFileError` → 400
`corrupt_file`; `ExtractionFailedError` → 502 `extraction_failed`.

### 8.3 Endpoints

All routes are sync `def`. Path param `id: uuid.UUID` (invalid → 422 `validation_error`);
look up with `str(id)`.

**`GET /health`** → 200 `Health(version=API_VERSION, demo_mode=settings.resolved_provider == "fake", model=provider.model_id)`.

**`POST /invoices`** (`status_code=201`, `response_model=Invoice`). With default settings
the call returns within ≈ 80 s even when every LLM attempt times out (§5.2).
Signature: `def upload(response: Response, file: UploadFile | None = File(None), svc=Depends(get_service))`.
1. `file is None` → 400 `missing_file` "Multipart part 'file' is required".
2. `data = file.file.read(settings.max_upload_bytes + 1)`; `len > max` → 413 `file_too_large`,
   details `{"max_bytes": 10485760}`.
3. `len == 0` → 400 `empty_file`.
4. `mime = sniff_mime(data)`; None → 415 `unsupported_file_type`,
   `received = file.content_type or "unknown"`,
   message `f"File type {received} is not supported. Upload a PNG, JPEG, WebP image or a PDF."`,
   details `{"received": received, "allowed": ["image/png","image/jpeg","image/webp","application/pdf"]}`
   (matches `contract/examples/error_unsupported_file.json`).
5. `t0 = perf_counter()`; `result = pipeline.run(...)` — `CorruptFileError` → 400
   `corrupt_file` "The file could not be read as an image or PDF"; `ExtractionFailedError e` →
   502 `extraction_failed` "The AI model could not extract this invoice after {e.attempts} attempt(s)",
   details `{"attempts": e.attempts, "reason": str(e)}`. Nothing is saved in either case.
6. `latency_ms = int((perf_counter() - t0) * 1000)`.
7. `id = str(uuid4())`, `now = utcnow()`; save file; insert row with
   `created_at = updated_at = now`, `approved_at = None`, `status = result.status`.
8. `response.headers["Location"] = f"/invoices/{id}"`; return `row_to_invoice(row)`.

**`GET /invoices`** `status: InvoiceStatus | None = None`, `limit: int = Query(50, ge=1, le=200)`,
`offset: int = Query(0, ge=0)` → 200 `list[Invoice]` (empty list if none). Bad values → 422.

**`GET /invoices/{id}`** → 200 / 404 `not_found` ("Invoice {id} not found").

**`PATCH /invoices/{id}`** body `InvoicePatch` (extra keys / wrong types / empty `fields` → 422)
1. 404 if missing; `status == "approved"` → 409 `invalid_state`
   ("Invoice is approved and can no longer be edited", details `{"status": "approved"}`).
2. `patch = body.fields`; `keys = patch.model_fields_set`;
   `updates = {k: normalize_scalar(k, getattr(patch, k)) for k in keys}` — the same cleanup
   as extraction (`app.graph.normalize.normalize_scalar`, §5.4, exported by B2; `line_items`
   and money pass through unchanged).
3. `current = InvoiceFields.model_validate(row.fields)`;
   `merged = InvoiceFields.model_validate({**current.model_dump(), **{k: _plain(v) for k, v in updates.items()}})`
   with `def _plain(v): return [i.model_dump() for i in v] if isinstance(v, list) else v`
   (normalise → merge → validate, in that order; `line_items` lists are dumped item by item —
   a list has no `model_dump`, so do not use a `hasattr(v, "model_dump")` check).
4. `confidence = {**row.field_confidence, **{k: 1.0 for k in keys}}`.
5. `extraction_errors = [e for e in row.extraction_errors if root_key(e) not in keys]`
   where `root_key("line_items[2].amount") == "line_items"`.
6. `issues = validate_invoice(merged, confidence, extraction_errors, today=today_fn(), threshold=...)`;
   `status = "needs_review" if issues else row.status`.
7. Save with `updated_at = utcnow()`; return 200 Invoice.

**`POST /invoices/{id}/approve`** no body → 404 / 409 if already approved / else
`status="approved"`, `approved_at = updated_at = utcnow()`, issues kept → 200.

**`GET /invoices/{id}/file`** → 404 `not_found` if no row; 404 `file_missing` if path
missing; else `FileResponse(path, media_type=row.mime_type,
headers={"Content-Disposition": f'inline; filename="{row.file_name}"'})`.

**`GET /stats`** → 200 `Stats` from `compute_stats(repo.all(), settings.evals_dir)`:
- `invoice_count = len(rows)`; `by_status` counts (all three keys always present).
- `totals_by_currency`: for rows whose `fields.total` is non-null, group by
  `fields.currency or "UNKNOWN"`, sum as Decimal (q2), `invoice_count` = rows in group;
  sort by total desc then currency asc.
- `avg_latency_ms = round(mean(latency_ms), 1)` or None when no rows.
- `latest_eval = load_latest_eval(evals_dir)`: read `evals_dir/"results.json"`;
  missing file, bad JSON or failing `EvalSummary.model_validate` on the six summary keys
  → None (log a warning). Read on every request (file is tiny). Never reads
  `results.fake.json`.

**`GET /invoices/export.xlsx`** (contract 1.1.0) `status: InvoiceStatus | None = None` (bad value →
422 `validation_error`, same as the list). **Declare this route in `routes/invoices.py` before
`GET /invoices/{id}`** — Starlette matches in declaration order and `id: uuid.UUID` would turn
`export.xlsx` into a 422. Handler (sync `def`, B1):
```python
@router.get("/invoices/export.xlsx", response_class=Response,
            responses={200: {"content": {XLSX_MIME: {}}, "description": "The workbook"}})
def export_xlsx(status: InvoiceStatus | None = None, svc=Depends(get_service)) -> Response:
    invoices = svc.export_rows(status)            # repo.list_all(status) → [row_to_invoice(r)]
    data = build_workbook(invoices)
    return Response(content=data, media_type=XLSX_MIME, headers={
        "Content-Disposition": f'attachment; filename="{export_filename(svc.today())}"',
        "X-Invoice-Count": str(len(invoices))})
```
`XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"`. `svc.today()`
returns `today_fn()` (injected in tests → `invoices-20261222.xlsx`). Workbook spec: §8.6.

`row_to_invoice(row)`: build `Invoice` from row (fields via `InvoiceFields.model_validate`,
issues via `Issue.model_validate`, confidence filtered to known keys).

### 8.4 Limits and CORS summary

- Max upload 10 MiB (`MAX_UPLOAD_MB`), 413 above. Only png/jpeg/webp/pdf by magic bytes.
- Pillow `Image.MAX_IMAGE_PIXELS = 50_000_000`; `DecompressionBombWarning` is promoted to an
  error inside `prepare_image` (§5.3) → 400 `corrupt_file`.
- CORS from `CORS_ORIGINS`; methods GET/POST/PATCH/OPTIONS; header Content-Type; no
  credentials; exposes `Location`, `Content-Disposition`, `X-Invoice-Count` (the web app reads
  the export count/filename from them). `*` is accepted in any mode but
  logs a startup warning unless the provider is `fake` (contract: `*` is meant for demo mode).
  500 responses carry CORS headers (catch-all middleware, §8.1).

### 8.5 Logging (B1)

Stdlib `logging` only (configured in `create_app`). `InvoiceService.upload` logs one INFO
line per successful upload: `pipeline_done invoice_id=%s model=%s attempts=%d status=%s issue_codes=%s latency_ms=%d`,
and one WARNING per `ExtractionFailedError` (`attempts`, `reason`). Never log field values,
model output, file bytes, file names or the API key. structlog / request-id middleware /
LangSmith are out of scope for v1 (architecture §7.4).

### 8.6 Excel export — `app/services/export_service.py` (B1)

Pure functions, no I/O besides an in-memory `BytesIO`; built with **openpyxl 3.1.5**
(`Workbook()`, not write-only mode — the workbook is small and needs autofilter/widths).

```python
XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
INVOICE_COLUMNS = ["id", "status", "vendor_name", "vendor_gstin", "invoice_number", "invoice_date",
                   "currency", "subtotal", "tax_total", "total", "issue_count", "issue_codes",
                   "created_at", "approved_at"]
LINE_COLUMNS = ["invoice_id", "invoice_number", "index", "description", "quantity", "unit_price", "amount"]
INR_FORMAT = '"₹"#,##0.00'; MONEY_FORMAT = "#,##0.00"
DATE_FORMAT = "yyyy-mm-dd"; DATETIME_FORMAT = "yyyy-mm-dd hh:mm:ss"
def export_filename(today: date) -> str: return f"invoices-{today:%Y%m%d}.xlsx"
def build_workbook(invoices: list[Invoice]) -> bytes
```

Rules (the contract operation description is the source of truth; this is the how):
1. Sheet 1 title `"Invoices"` (the default active sheet, renamed), sheet 2 `"Line items"`
   (`wb.create_sheet`). Header row = the column names above, verbatim, `Font(bold=True)`.
2. One "Invoices" row per invoice in the given order (newest first). `status` is the wire string.
   `issue_count = len(issues)`; `issue_codes = ", ".join(dict.fromkeys(i.code for i in issues))`
   or `None` when empty.
3. Money cells (subtotal, tax_total, total; unit_price, amount): `float(Decimal)` or `None`;
   `number_format = INR_FORMAT` if `currency in (None, "INR")` else `MONEY_FORMAT`.
   `quantity`: float as is, format `General`.
4. `invoice_date`: `date.fromisoformat(v)` when it parses → date cell, `DATE_FORMAT`; else the raw
   string; `None` → empty. `created_at` / `approved_at`: timezone-naive UTC `datetime`
   (openpyxl rejects tz-aware datetimes), `DATETIME_FORMAT`.
5. "Line items": for each invoice (same order), for `index, li in enumerate(fields.line_items)`:
   `invoice_id, invoice_number, index, description, quantity, unit_price, amount`.
6. Both sheets: `ws.freeze_panes = "A2"`; `ws.auto_filter.ref = f"A1:{get_column_letter(ncols)}{max(1, nrows)}"`
   (`nrows` includes the header, so an empty export filters `A1:N1` / `A1:G1`);
   column width = `min(60, max(len(header), max(len(display_text(cell)))) + 2)` where
   `display_text` is `f"{v:,.2f}"` for money, `yyyy-mm-dd[ hh:mm:ss]` for dates, `str(v)` otherwise.
7. `buf = BytesIO(); wb.save(buf); return buf.getvalue()`.
8. Empty input → valid workbook with only the two header rows. Never write formulas; text that
   starts with `=`, `+`, `-` or `@` (vendor names, descriptions) is written with
   `cell.data_type = "s"` after assignment so Excel never evaluates it (CSV/formula injection guard).

`InvoiceService.export_rows(status: str | None) -> list[Invoice]` = `[row_to_invoice(r) for r in repo.list_all(status)]`;
`InvoiceService.today() -> date` = `self.today_fn()`. Both live in `invoice_service.py` (B1).

---

## 9. Evals

### 9.1 Ground truth format (`evals/data/inv_XXX.json`)

```json
{
  "id": "inv_007",
  "file": "inv_007.png",
  "layout": "classic",
  "gst": true,
  "fields": { "...": "InvoiceFields exactly as printed (money as numbers, date yyyy-mm-dd)" },
  "expected_status": "needs_review",
  "injected_errors": ["total_mismatch"],
  "notes": "total printed 500 higher than subtotal + tax"
}
```

Owner can add real invoices as `evals/data/real_*.{png,jpg,pdf}` + same-shaped JSON
(`injected_errors: []`, `expected_status` set by hand from the printed math).

### 9.2 Generator — `evals/generate.py`

`python ../evals/generate.py --seed 42 --out ../evals/data [--count N]` (run from
`backend/` with `uv run`). `--count` defaults to 20 and exists for tests only; the fixed
error ids below apply only when `count ≥ 19` (with fewer, only the ids that exist get
their error). Deterministic with `random.Random(seed)`; generated files are **committed**
so hashes are stable for FakeProvider and runs are reproducible.

- 20 invoices, ids `inv_001…inv_020`.
- Layouts (round-robin with shuffle):
  - `classic` — A4 1240×1754 white, bordered line-item table, seller block top-left, "TAX INVOICE" title, totals block bottom-right.
  - `modern` — A4, coloured header band with vendor name in white, borderless zebra rows, totals in a shaded box.
  - `receipt` — narrow 640×(auto) thermal-receipt style, monospace font, dashed separators.
- Fonts: try in order per role (regular/bold/mono) from a candidate list of system paths
  (`C:/Windows/Fonts/arial.ttf, arialbd.ttf, times.ttf, cour.ttf, calibri.ttf`,
  `/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf, DejaVuSans-Bold.ttf, DejaVuSansMono.ttf, DejaVuSerif.ttf`,
  `/System/Library/Fonts/Supplemental/Arial.ttf, Courier New.ttf`); fallback
  `ImageFont.load_default(size=N)`. Each invoice picks a font family at random.
- Content: 14 GST invoices (INR, seller GSTIN valid by regex; intra-state CGST 9%+SGST 9%
  for 10, IGST 18% for 4; GST rates 5/12/18 mixed), 6 non-GST (2 INR small vendors with no
  GSTIN, 2 USD, 1 EUR, 1 GBP with "VAT" or no tax). 1–6 line items, quantities mostly
  integers plus some `2.5`, unit prices 2 dp. Vendor/item names from built-in lists
  (Indian and international). Dates between 2025-01-01 and 2026-11-30 printed in mixed
  formats (`05/03/2026`, `05-Mar-2026`, `March 5, 2026`, `2026-03-05`) — ground truth is ISO.
  Money printed with Indian grouping for INR (`1,18,000.00`), western grouping otherwise;
  write "Rs." instead of "₹" unless the chosen font has the glyph.
- Also print a buyer block ("Bill To") with its own GSTIN on some GST invoices (tests
  that the model picks the *seller* GSTIN).
- Deliberate errors on exactly 5 (fixed ids so docs/tests can refer to them):
  `inv_004` total_mismatch (+500), `inv_009` subtotal_mismatch (printed subtotal = true
  subtotal − 250; printed total = **printed** subtotal + tax, so only `subtotal_mismatch` fires),
  `inv_013` line_amount_mismatch (one row amount +100, subtotal = printed amounts),
  `inv_016` invalid_gstin (14th char `Y` instead of `Z`), `inv_019` total_mismatch (tax
  omitted from total). All others are arithmetically consistent and
  `expected_status = "auto_approved"`.
- Realism: 4 invoices rotated ±0.5–1.5° (white fill), 3 with `GaussianBlur(0.6)`,
  2 with light gaussian noise. Saved as PNG.
- Each JSON's `fields` is built from the same values used to draw the image.

### 9.3 Metrics — `evals/metrics.py` (pure functions, unit-tested)

```python
SCALAR = ["vendor_name","vendor_gstin","invoice_number","invoice_date","currency",
          "subtotal","tax_total","total"]
def norm_text(s) -> str | None      # casefold, remove non-alphanumerics; "" → None
def norm_id(s) -> str | None        # upper, remove spaces/-/ and /
def field_match(key, pred, truth, *, normalized: bool) -> bool
    # money keys: both None, or both non-None and |a-b| <= 0.01
    # exact: str(pred) == str(truth) (after None handling)
    # normalized: vendor_name → norm_text; vendor_gstin/invoice_number → norm_id;
    #             invoice_date/currency → strip().upper()
def match_line_items(pred: list, truth: list) -> tuple[int, int, int]   # tp, n_pred, n_truth
    # greedy: for each truth item find first unused pred with
    # difflib.SequenceMatcher(None, norm_text(d1), norm_text(d2)).ratio() >= 0.8
    # and |amount diff| <= 0.01
def prf(tp, n_pred, n_truth) -> tuple[float, float, float]   # 0/0 → 1.0 when both empty
```

### 9.4 Runner — `evals/run_evals.py`

`uv run python ../evals/run_evals.py [--provider auto|fake|gemini] [--data DIR] [--limit N] [--delay S] [--out-prefix P]`
(run from `backend/`; the script inserts `<repo>/backend` into `sys.path` and imports `app`).

1. Build `Settings()` (overriding `llm_provider` from `--provider`), `make_provider`,
   `InvoicePipeline(provider, settings)` — **the exact production pipeline**.
2. For each `*.json` in data dir (sorted): read file, `sniff_mime`, time `pipeline.run`.
   `ExtractionFailedError` → record failure: all fields count wrong, predicted status
   `needs_review`, 0 TP line items. `--delay` (default 4.0 s for gemini, 0 for fake)
   between calls to respect free-tier rate limits.
3. Metrics:
   - per-field exact and normalized accuracy, each reported two ways in `per_field`:
     `non_null` (pairs whose ground truth is non-null) and `all` (null == null counts as
     correct);
   - `field_accuracy` (the headline, shown by `/stats`) = mean normalized accuracy over
     (invoice, scalar field) pairs **whose ground truth is non-null** — a null truth (e.g.
     `vendor_gstin` on non-GST invoices) is not counted, so empty fields cannot inflate it.
     The null-inclusive figure is reported as `field_accuracy_all`. `results.md` and the
     README label the headline as "field accuracy (non-null ground truth, normalised)";
   - line items micro P/R/F1 → `line_item_f1`;
   - routing: positive = `needs_review`; precision, recall, accuracy, confusion
     `{tp, fp, fn, tn}` → `routing_accuracy`;
   - latency mean / p50 / p95 ms; failures count.
4. Output `results.json`:
   ```json
   {"run_at":"2026-12-22T10:00:00Z","model":"gemini-3.8-flash","provider":"gemini",
    "invoice_count":20,"field_accuracy":0.0,"line_item_f1":0.0,"routing_accuracy":0.0,
    "field_accuracy_all":0.0,
    "dataset_sha256":"<hex>","git_commit":"<short sha or 'unknown'>",
    "per_field":{"vendor_name":{"non_null":{"exact":0.0,"normalized":0.0,"n":20},
                                "all":{"exact":0.0,"normalized":0.0,"n":20}}},
    "line_items":{"precision":0.0,"recall":0.0,"f1":0.0},
    "routing":{"precision":0.0,"recall":0.0,"accuracy":0.0,"confusion":{"tp":0,"fp":0,"fn":0,"tn":0}},
    "latency_ms":{"mean":0.0,"p50":0.0,"p95":0.0},"failures":0,
    "per_invoice":[{"id":"inv_001","expected_status":"auto_approved","status":"auto_approved",
                    "issue_codes":[],"field_correct":{"total":true},"line_tp":3,"n_pred":3,"n_truth":3,
                    "latency_ms":2100}]}
   ```
   (`model` = model from the first successful `PipelineResult`; floats rounded to 4 dp.)
   plus `results.md`: title, run time, model, summary table (field accuracy, line-item
   F1, routing precision/recall/accuracy, mean latency), per-field table, list of
   misrouted invoices. Printed to stdout too.
   Provenance keys: `dataset_sha256` = SHA-256 over, for each GT JSON in sorted file-name
   order, the file's bytes followed by its image's bytes; `git_commit` =
   `git rev-parse --short HEAD` (or `"unknown"` if git is unavailable); `provider` =
   `fake|gemini`. `/stats` reads only the six `EvalSummary` keys and ignores the rest.
5. **Honesty rules** (which file gets written):
   - provider `fake` → `results.fake.json` / `results.fake.md` (header line: "Demo mode —
     FakeProvider echoes ground truth; these numbers test the pipeline, not the model.");
   - real provider but `--limit` given or `--data` not the default `evals/data` →
     `results.partial.json` / `results.partial.md`;
   - only a real provider over the full default dataset writes `results.json` / `results.md`.
   `results.fake.*` and `results.partial.*` are git-ignored and never read by `/stats`, so the
   dashboard only shows full real-model runs. `tests/evals/test_metrics.py` also loads the
   committed `evals/results.json` (if present) and recomputes `field_accuracy`,
   `line_item_f1`, `routing_accuracy` from its `per_invoice` entries (each carries
   `field_correct` for non-null-truth fields, `line_tp`, `n_pred`, `n_truth`, `status`,
   `expected_status`), asserting equality to 4 dp — a hand-edited file fails the test.

---

## 10. Testing strategy

`tests/conftest.py` fixtures:
- `settings(tmp_path)` → `Settings(llm_provider="fake", db_url=f"sqlite:///{tmp_path/'t.db'}", upload_dir=tmp_path/'up', evals_dir=tmp_path/'evals', fake_latency_ms=0, llm_backoff_base_s=0, cors_origins="http://localhost:8080")`, with `_env_file=None`.
- `fixed_today` → `date(2026, 12, 22)`.
- `app(settings)` → `create_app(settings, provider=FakeProvider(settings.evals_dir/'data', 0), today_fn=lambda: fixed_today)`; `client` → `TestClient(app)`.
- `png_bytes()`, `jpeg_bytes()`, `webp_bytes()` (small Pillow images), `pdf_bytes()`
  (`Image.save(buf, "PDF")`), `make_eval_dir(tmp_path)` writing one GT json + png.

| Suite | Owner | Covers |
|---|---|---|
| `unit/test_money.py` | B1 | to_decimal parsing (`"Rs. 1,18,000.50"`), q2 half-up (`0.125→0.13`), fmt2 |
| `unit/test_sniff.py`, `test_storage.py` | B1 | each magic, unknown → None; filename sanitising; path scheme; traversal guard |
| `unit/test_stats_service.py` | B1 | grouping, UNKNOWN currency, sort, avg None, latest_eval missing/invalid/valid |
| `api/*` | B1 | every status code in the contract: 201+Location, 400 missing/empty/corrupt (incl. `file` sent as a text field → 400 `missing_file`), 415 details contain `received` + `allowed`, 500 envelope with CORS header, 413, 415, 502 (provider that always raises), 404, 409, 422 (bad uuid, bad limit, empty patch, extra key, `line_items: null`), PATCH merge (absent vs null, confidence=1.0, re-validation, status rules), approve twice, file download headers, CORS preflight from allowed origin |
| `api/test_export.py` | B1 | `GET /invoices/export.xlsx`: 200, `content-type` = xlsx mime, `content-disposition` = `attachment; filename="invoices-20261222.xlsx"` (fixed_today), `x-invoice-count`; `openpyxl.load_workbook(BytesIO(body))` has sheets `["Invoices", "Line items"]` with the exact header rows; row counts (invoices + 1, sum of line items + 1) after uploading 2 invoices; `?status=needs_review` keeps only those rows; `?status=bogus` → 422 envelope; empty DB → headers only; header bold, `freeze_panes == "A2"`, autofilter set, money cell `number_format` for INR; CORS `access-control-expose-headers` contains `Content-Disposition` for an allowed origin; the route is not shadowed by `/invoices/{id}` |
| `unit/test_normalize.py`, `test_imaging.py`, `test_fake_provider.py`, `test_gemini_mapping.py` | B2 | date formats, currency map, bad money → extraction_errors; PDF page 1 → PNG, corrupt → error, downscale; fake hash/stem/canned determinism; Gemini error→retryable mapping (monkeypatched client) |
| `graph/test_pipeline.py` | B2 | fake happy path → auto_approved; canned #2 → needs_review; `FlakyProvider` fails twice then succeeds → attempts=3; always-retryable → ExtractionFailedError after 3; non-retryable → after 1; a recording `sleep_fn` receives backoff args `[1.0, 2.0]` when base=1 |
| `unit/test_rules.py` | B3 | each rule: pass, fail at tolerance boundary (diff 1.00 passes, 1.01 fails), null handling, message text, issue order, GSTIN valid/invalid samples, future date with injected today; a line with `amount` None → `missing_field` on `line_items[i].amount` (not duplicated when already in extraction_errors); subtotal None + lines + mismatching total → `total_mismatch` via sum of amounts; `low_confidence` not raised for a null field |
| `contract/test_examples.py` | B3 | each `contract/examples/*.json` validates against its OpenAPI schema (jsonschema Draft 2020-12) **and** loads into the matching Pydantic model |
| `contract/test_routes_parity.py` | B3 | openapi.yaml passes `openapi_spec_validator.validate`; every path+method in the yaml exists in `app.openapi()` and vice versa |
| `contract/test_live_responses.py` | B3 | drive the app with TestClient (upload png+pdf, list, get, patch, approve, stats, health, and 400/404/409/413/415/422 errors) and validate each body against the contract schema |
| `evals/test_metrics.py`, `test_generator.py` | B3 | metric functions; generator with `--count 3` into tmp produces images + JSON whose arithmetic matches `expected_status` via `validate_invoice` |

Test import paths and the module-level app (read before writing tests):
- `evals/` is **not** on pytest's `pythonpath` (only `.` = `backend/`). B3 adds
  `tests/evals/conftest.py` that inserts `REPO_DIR / "evals"` at the front of `sys.path`
  (`REPO_DIR = Path(__file__).resolve().parents[3]`), and the eval tests import `metrics` and
  `generate` as **top-level modules** (`import metrics`, `import generate`), not `evals.metrics`.
- `evals/generate.py` exposes `main(argv: list[str] | None = None) -> int` (argparse on `argv`);
  `test_generator.py` calls `generate.main(["--count", "3", "--out", str(tmp_path)])` in-process
  (no subprocess) and asserts on the files written.
- `app/main.py` has a module-level `app = create_app()` which, on import, resolves the default
  settings and creates `backend/data/` (DB + uploads). Tests must not rely on (or import) the
  module-level `app`; they import `create_app` and build their own app from the `settings`
  fixture (tmp paths). Importing `app.main` is unavoidable to get `create_app`, so the side
  effect is accepted (`backend/data/` is git-ignored); no test asserts anything about it.

Schema validator helper (in `tests/contract/_schema.py`):

```python
SPEC = yaml.safe_load((REPO_DIR / "contract" / "openapi.yaml").read_text(encoding="utf-8"))
def validator_for(name: str) -> Draft202012Validator:
    schema = {"$ref": f"#/components/schemas/{name}", "components": SPEC["components"]}
    return Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)
def array_validator_for(name: str):
    return Draft202012Validator({"type": "array", "items": {"$ref": f"#/components/schemas/{name}"},
                                 "components": SPEC["components"]},
                                format_checker=Draft202012Validator.FORMAT_CHECKER)
```

Definition of done for backend: `uv run pytest` green, `uv run ruff check .` clean,
server starts with no `.env` (demo mode), `run_evals.py --provider fake` completes.
(Phase-0 TestClient import gate: §1.)

---

## 11. Work split — 3 parallel backend builders

Disjoint file ownership. A builder never edits another builder's files; if an interface
in §4 must change, message the integration agent, who updates this doc first.

| Builder | Owns (exclusive) |
|---|---|
| **B1 — API + storage + foundation** | `backend/pyproject.toml`, `uv.lock`, `.env.example`, `.gitignore`, `app/__init__.py`, `app/main.py`, `app/schemas.py`, `app/errors.py`, `app/core/**`, `app/db/**` (incl. `InvoiceRepo.list_all`), `app/services/**` (incl. `export_service.py`, §8.6), `app/api/**` (incl. the export route), `tests/conftest.py`, `tests/unit/test_money.py`, `test_sniff.py`, `test_storage.py`, `test_stats_service.py`, `tests/api/**` (incl. `test_export.py`) |
| **B2 — LangGraph + LLM** | `app/llm/**`, `app/graph/**`, `tests/graph/**`, `tests/unit/test_normalize.py`, `test_imaging.py`, `test_fake_provider.py`, `test_gemini_mapping.py` |
| **B3 — Validation + evals + contract tests** | `app/validation/**`, `evals/**` (generate.py, metrics.py, run_evals.py, README.md, data/, results.*), `tests/unit/test_rules.py`, `tests/contract/**`, `tests/evals/**` |

Every `__init__.py` belongs to the owner of that package (all empty).

```mermaid
gantt
  dateFormat HH:mm
  axisFormat %H:%M
  section B1
  Phase0 pyproject, uv sync, core/*, schemas, errors :b1a, 00:00, 20m
  db, storage, sniff, service, routes, api tests      :b1b, after b1a, 70m
  wire real pipeline in main.py, run full suite       :b1c, after b1b, 20m
  section B2
  Phase0 llm/base.py, graph/state.py                  :b2a, 00:00, 10m
  imaging, normalize, prompt, schema, fake, gemini    :b2b, after b2a, 50m
  nodes, build.py, pipeline tests                     :b2c, after b2b, 30m
  section B3
  Phase0 rules.py signatures (stubs returning [])     :b3a, 00:00, 10m
  rules + test_rules                                  :b3b, after b3a, 30m
  generate.py + data, metrics, run_evals              :b3c, after b3b, 50m
  contract tests                                      :b3d, after b3c, 20m
```

Order and hand-offs:
1. **Phase 0 (first ~20 min, parallel):** B1 creates `pyproject.toml`, runs `uv sync` and the
   TestClient import gate (§1)
   (others wait for the venv only to *run* code, not to write it), plus
   `core/config.py`, `core/money.py`, `core/timeutil.py`, `core/exceptions.py`,
   `schemas.py` exactly as §4. B2 writes `llm/base.py` and `graph/state.py` exactly as
   §4. B3 writes `validation/rules.py` with the §4.10 signatures (stubs) so B2 can import.
2. **Phase 1 (parallel):** each builder implements its area against §4 interfaces.
   B1 tests routes with a stub `InvoicePipeline`-compatible object
   (`run()` returning a fixed `PipelineResult`) until B2 lands, then switches the
   fixtures to the real pipeline + FakeProvider. B2 tests the pipeline with in-test
   providers (`FlakyProvider`, `AlwaysFailProvider`). B3 tests rules standalone; the
   generator only needs Pillow; `run_evals.py` needs B2's pipeline (integrate last).
3. **Interface points:** B1→B2: `InvoicePipeline.run`, `PipelineResult`,
   `make_provider`, `normalize_scalar(key, value)`; B1→B3: `validate_invoice`,
   `route_status` (used by PATCH); B2→B3: `validate_invoice` (validate node);
   B3→B2/B1: `evals/data/*.json` format (FakeProvider index, run_evals).
4. **Phase 2 (integration agent):** `uv run pytest` whole suite, start server in demo
   mode, `curl` a sample upload, run `run_evals.py --provider fake`, diff live responses
   against the contract, report mismatches to the owning builder.
