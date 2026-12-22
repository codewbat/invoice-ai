# InvoiceAI

**Upload an invoice photo or PDF. A vision LLM extracts the fields, plain Python rules check the math, and anything that does not add up goes to a human review queue.**

FastAPI + LangGraph backend, and one Kotlin Compose Multiplatform client that runs on Android and in the browser (Wasm).

| Dashboard | Review queue (issue highlighted) |
|---|---|
| ![Dashboard](docs/screenshots/web-dashboard.png) | ![Review queue](docs/screenshots/web-review.png) |
| **Invoice detail (dark theme)** | **Invoices list + Excel export** |
| ![Invoice detail, dark theme](docs/screenshots/web-detail.png) | ![Invoices list with export](docs/screenshots/web-invoices-export.png) |

| Phone: home | Phone: invoice that needs review |
|---|---|
| <img src="docs/screenshots/mobile-home.png" width="280" alt="Phone home screen"> | <img src="docs/screenshots/mobile-detail.png" width="280" alt="Phone invoice detail"> |

<sub>Screenshots come from the web build in demo mode (`LLM_PROVIDER=fake`) with invoices from `evals/data/`. The phone shots use a 375×812 viewport. The Android app uses the same Compose UI code.</sub>

## How it works

```mermaid
flowchart LR
    upload["Upload<br/>PNG / JPEG / WebP / PDF"] --> prepare
    subgraph Graph["LangGraph pipeline"]
        prepare["prepare<br/>check file bytes, PDF page 1 → PNG"]
        extract["extract<br/>vision LLM → JSON fields<br/>+ per-field confidence<br/>(retry with backoff)"]
        validate["validate<br/>9 deterministic rules"]
        route{"route"}
        prepare --> extract --> validate --> route
    end
    route -->|no issues| auto["auto_approved"]
    route -->|any issue| review["needs_review"]
    review --> human["Human review<br/>edit fields → validation re-runs → approve"]
    human --> approved["approved"]
    auto --> export[("Excel export")]
    approved --> export
```

The LLM only proposes field values. It never decides the status. Whether an invoice is
`auto_approved` or `needs_review` is decided by unit-tested Python rules, and editing an
invoice never auto-approves it. A person has to press Approve.

## Features

- **Vision extraction with per-field confidence.** Vendor, GSTIN, invoice number, date, currency,
  line items, subtotal, tax and total, each with its own confidence score. Gemini Flash is called
  with a JSON response schema.
- **9 deterministic validation rules:** missing fields, line amount = qty × rate, subtotal = sum
  of lines, total = subtotal + tax (±1.00), GSTIN format, invalid or future dates, invalid
  currency, low confidence, and extraction failure.
- **Review queue.** Flagged fields are highlighted next to the original image. The reviewer
  fixes them (`PATCH` re-runs validation) and approves.
- **Excel export.** `GET /invoices/export.xlsx` returns an `Invoices` sheet and a `Line items`
  sheet with typed numbers and dates, frozen bold headers and autofilter. Cells are escaped to
  block formula injection.
- **Android + Web from one Kotlin codebase.** Compose Multiplatform with adaptive layouts: a
  two-pane list/detail view on wide screens and bottom navigation on phones. Light and dark
  themes.
- **Demo mode.** Without an API key the backend uses `FakeProvider`, so the whole app runs
  offline. The UI shows a `DEMO` badge.
- Upload limit of 10 MB, file type checked from the file bytes, one JSON error format,
  OpenAPI contract in [`contract/openapi.yaml`](contract/openapi.yaml).

## Tech stack

| Layer | Tools |
|---|---|
| Backend | Python 3.12, FastAPI, Pydantic v2, LangGraph, SQLModel + SQLite, google-genai (Gemini Flash), Pillow, pypdfium2, openpyxl |
| Client | Kotlin, Compose Multiplatform (Android + wasmJs), Ktor client, kotlinx.serialization, Navigation |
| Tooling | uv, pytest, ruff, Gradle wrapper, OpenAPI 3.1 contract tests |

## Quickstart

### Backend

Requires Python 3.12 and [uv](https://docs.astral.sh/uv/).

```bash
cd backend
uv sync
LLM_PROVIDER=fake uv run uvicorn app.main:app --port 8000   # demo mode, no key
```

To use a real model, copy `backend/.env.example` to `backend/.env` and set
`GEMINI_API_KEY=...`. With the default `LLM_PROVIDER=auto`, the backend uses Gemini when a key
is set and demo mode when it is not. `.env` is git-ignored. Do not commit a key.

```bash
curl http://127.0.0.1:8000/health
curl -F "file=@../evals/data/inv_004.png" http://127.0.0.1:8000/invoices   # lands in needs_review
```

API docs are served at http://127.0.0.1:8000/docs.

### App (Android + Web)

Requires JDK 17+ (Android Studio's bundled JBR works) and the Android SDK.

```bash
cd app
./gradlew :composeApp:wasmJsBrowserDevelopmentRun     # web dev server on http://localhost:8080
./gradlew :composeApp:wasmJsBrowserDistribution       # static build in composeApp/build/dist/wasmJs/productionExecutable
./gradlew :androidApp:assembleDebug                   # APK in androidApp/build/outputs/apk/debug/
```

By default, the web app calls port 8000 on the host that served the page. Add `?api=<url>` to
the page URL to use a different backend. The Android emulator reaches the host at
`http://10.0.2.2:8000`. You can change the backend URL in Settings on both platforms.

## Tests

| Suite | Command | Result (measured 22 Dec 2026) |
|---|---|---|
| Backend: unit, graph, API, contract, eval-metrics tests | `cd backend && LLM_PROVIDER=fake uv run pytest` | 383 passed |
| Backend lint | `cd backend && uv run ruff check .` | clean |
| App: shared `commonTest` (view models, DTO contract, money formatting, export) | `cd app && ./gradlew :composeApp:testAndroidHostTest :composeApp:wasmJsTest` | 92 tests, 0 failures on each target |

## Evals

The repo includes 20 synthetic invoices with ground truth (`evals/data/`): three layouts,
GST and non-GST invoices, rotation, blur and noise. Five of them contain a deliberate error that
must be routed to review. The runner sends them through the same `InvoicePipeline` the API uses.

```bash
cd backend
uv run python ../evals/run_evals.py --provider fake     # checks the pipeline end to end
uv run python ../evals/run_evals.py --provider gemini   # real model, needs GEMINI_API_KEY
```

It reports field accuracy, line-item F1, routing precision and recall for `needs_review`, and
latency p50/p95. The fake run only shows that the pipeline works. `FakeProvider` echoes the
ground truth, so its scores say nothing about model quality.

### Results with a real model

Run on 22 Dec 2026 with `gemini-3.5-flash-lite`, all 20 invoices, 0 extraction failures
(full table: [`evals/results.md`](evals/results.md)):

| Metric | Result |
|---|---|
| Field accuracy (8 header fields) | **100%** |
| Line-item F1 | **100%** |
| Review routing (5 invoices with deliberate errors) | **100%** precision and recall, 0 misrouted |
| Latency per invoice | p50 3.8 s · p95 12.3 s |

**Read these with care.** The invoices are generated, clean, printed layouts, which are easy for a
current vision model. Real phone photos of crumpled or handwritten bills will score lower. The
useful signal here is that the whole pipeline (extraction → validation → routing) is wired
correctly end to end, and that the eval harness can measure it. Adding real-world bills to
`evals/data/` is the next step.

No numbers are typed in by hand: they come from `run_evals.py`, and a test recomputes the
headline metrics of the committed `results.json` from its per-invoice rows. A run where any
invoice fails to extract (for example a quota error) is written to `results.incomplete.*` and
never reaches the dashboard. See [`evals/README.md`](evals/README.md).

## Repository layout

```
backend/    FastAPI app, LangGraph pipeline (app/graph), validation rules (app/validation), tests
app/        Compose Multiplatform client: composeApp (shared UI + web), androidApp
evals/      synthetic dataset, generator, metrics, runner
contract/   OpenAPI 3.1 contract + example payloads
docs/       design docs, UI mockups, screenshots
```

Design docs: [`docs/design.md`](docs/design.md), [`docs/architecture.md`](docs/architecture.md),
[`docs/backend-design.md`](docs/backend-design.md),
[`docs/frontend-design.md`](docs/frontend-design.md), [`docs/plan.md`](docs/plan.md).

## License

MIT. See [LICENSE](LICENSE). The bundled Inter and JetBrains Mono fonts are under the SIL Open
Font License 1.1, see [LICENSE-fonts](LICENSE-fonts).
