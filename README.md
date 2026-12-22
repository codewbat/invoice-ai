# InvoiceAI

Upload an invoice photo or PDF. A vision LLM pulls out the fields, deterministic Python rules
check the math, GSTIN and dates, and anything that does not add up goes to a human review queue.
Approved invoices can be exported to Excel.

- **Backend:** FastAPI + LangGraph pipeline (prepare → extract with retries → validate → route), SQLite.
- **Client:** one Kotlin Compose Multiplatform codebase that runs as an Android app and as a web app (Wasm).
- **Evals:** a reproducible set of 20 synthetic invoices with ground truth and a runner that uses the production pipeline.

The LLM never decides the status. It only proposes field values. Whether an invoice is
`auto_approved` or `needs_review` is decided by plain, unit-tested Python rules.

## Architecture

```mermaid
flowchart LR
    subgraph Client["Compose Multiplatform app"]
        android["Android"]
        web["Web (wasmJs)"]
    end
    subgraph Backend["FastAPI backend (uvicorn :8000)"]
        api["REST API<br/>/invoices, /stats, /health,<br/>/invoices/export.xlsx"]
        subgraph Graph["LangGraph InvoicePipeline"]
            prepare["prepare<br/>sniff, PDF page 1 / image → PNG"]
            extract["extract<br/>LLM call + retry/backoff"]
            validate["validate<br/>9 deterministic rules"]
            route["route<br/>auto_approved / needs_review"]
            prepare --> extract --> validate --> route
        end
        api --> prepare
        export["Excel export<br/>(openpyxl, 2 sheets)"]
        api --> export
    end
    llm[("Gemini Flash (vision)<br/>or FakeProvider in demo mode")]
    db[("SQLite + upload dir<br/>backend/data/")]
    evals[["evals/run_evals.py"]]

    android -->|HTTP JSON + multipart| api
    web -->|HTTP + CORS| api
    extract --> llm
    api --> db
    evals -->|same InvoicePipeline| prepare
```

The HTTP API is defined in [`contract/openapi.yaml`](contract/openapi.yaml) (v1.1.0). The design
docs are in [`docs/`](docs/): `design.md`, `architecture.md`, `backend-design.md`,
`frontend-design.md` and `ui-mockups.html`.

## Features

- Upload PNG, JPEG, WebP or PDF, up to 10 MB. The file type is checked from its bytes, not its name.
- Field extraction: vendor name, vendor GSTIN, invoice number, date, currency, line items,
  subtotal, tax and total, each with a per-field confidence.
- Validation rules: missing fields, line amount = qty × rate, subtotal = sum of lines,
  total = subtotal + tax (±1.00 tolerance), GSTIN format, dates that are invalid or
  in the future, invalid currency, low confidence, and extraction errors.
- Review queue: flagged fields are highlighted, a reviewer edits them (`PATCH` re-runs
  validation), then approves. An edit never auto-approves an invoice.
- **Excel export:** `GET /invoices/export.xlsx` (optional `?status=` filter) returns a workbook
  with an `Invoices` sheet and a `Line items` sheet. Headers are bold and frozen, with an
  autofilter. Money and date columns are real numbers and dates, not text. Cells that start like
  a formula are escaped to block formula injection. The response carries `Content-Disposition`
  and `X-Invoice-Count`, and both are exposed through CORS for the web app.
- Dashboard (`GET /stats`): counts by status, totals per currency, average latency, and the
  latest real eval result if one has been committed.
- Retries with exponential backoff for retryable LLM errors. Errors come back as a single JSON
  error envelope.

## Quick start

### Backend (demo mode, no API key needed)

Requires Python 3.12 and [uv](https://docs.astral.sh/uv/).

```bash
cd backend
uv sync
cp .env.example .env            # optional; defaults work without it
LLM_PROVIDER=fake uv run uvicorn app.main:app --port 8000
```

Then check it:

```bash
curl http://127.0.0.1:8000/health
curl -F "file=@../evals/data/inv_004.png" http://127.0.0.1:8000/invoices   # needs_review: total_mismatch
curl -o invoices.xlsx http://127.0.0.1:8000/invoices/export.xlsx
```

Interactive API docs are at http://127.0.0.1:8000/docs.

Run the tests and the linter:

```bash
cd backend
LLM_PROVIDER=fake uv run pytest
uv run ruff check .
```

### App (Android + Web)

Requires a JDK 17+ (Android Studio's bundled JBR works) and the Android SDK. The Gradle wrapper is
included, so no global Gradle is needed.

```bash
cd app
./gradlew :composeApp:wasmJsBrowserDevelopmentRun   # web app at http://localhost:8080
./gradlew :androidApp:assembleDebug                 # APK in androidApp/build/outputs/apk/debug/
./gradlew :androidApp:installDebug                  # install on a running emulator / device
```

The web app calls port 8000 on the host that served the page by default (`http://localhost:8000` locally); `?api=<url>` on the page URL overrides it. The Android emulator reaches the host at
`http://10.0.2.2:8000`. The base URL can be changed in the app's settings.

## Demo mode vs Gemini

| `LLM_PROVIDER` | Behaviour |
|---|---|
| `fake` | Demo mode. `FakeProvider` returns the ground truth for the eval images (matched by hash or file name), or one of 3 canned invoices for any other file. No network, no key. `/health` reports `demo_mode: true`. |
| `gemini` | Calls Google Gemini Flash with the invoice image and a JSON response schema. Needs `GEMINI_API_KEY`. |
| `auto` (default) | Gemini if `GEMINI_API_KEY` is set, otherwise demo mode. |

To use Gemini, put your own key in `backend/.env` (`GEMINI_API_KEY=...`). The `.env` file is
git-ignored. Never commit a key.

## Evals

The full guide is in [`evals/README.md`](evals/README.md). Run these from `backend/`:

```bash
uv run python ../evals/run_evals.py --provider fake     # pipeline check -> evals/results.fake.{json,md}
uv run python ../evals/run_evals.py --provider gemini   # real model    -> evals/results.{json,md}
```

Fake runs only show that the pipeline works end to end. FakeProvider echoes the ground truth,
so its 100% scores say nothing about model quality. Fake and partial runs are written to
git-ignored files and never to `results.json`. A test recomputes the headline numbers of a
committed `results.json` from its per-invoice rows, so a hand-edited file fails the suite.

### Results

> **No real-model results yet.** This table is filled in only from `evals/results.md`
> after a full run with a real key (`--provider gemini`). No number here is typed by hand.

| Metric | Value |
|---|---|
| Model | _run with a real key_ |
| Field accuracy (normalised) | _run with a real key_ |
| Line-item F1 | _run with a real key_ |
| Routing precision / recall (needs_review) | _run with a real key_ |
| Latency p50 / p95 | _run with a real key_ |

## Tech stack

- **Backend:** Python 3.12, FastAPI, Pydantic v2, pydantic-settings, SQLModel + SQLite,
  LangGraph, google-genai (Gemini), Pillow + pypdfium2, openpyxl, uv, pytest, ruff.
- **Client:** Kotlin, Compose Multiplatform (Android + wasmJs), Ktor client,
  kotlinx.serialization, Gradle wrapper.
- **API contract:** OpenAPI 3.1 ([`contract/openapi.yaml`](contract/openapi.yaml)) with example
  payloads in [`contract/examples/`](contract/examples/). Contract tests check live responses
  against it.

## Repository layout

```
backend/    FastAPI app, LangGraph pipeline, validation rules, tests
app/        Compose Multiplatform client (Android + Web)
evals/      synthetic dataset, generator, metrics, runner
contract/   OpenAPI contract + examples
docs/       design, architecture, backend/frontend design, UI mockups, plan
```

## License

MIT. See [LICENSE](LICENSE).
