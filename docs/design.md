# InvoiceAI — design

Date: 2026-12-22 · Owner: Kanishk Dutt Sharma

## Why
Portfolio project for AI developer job applications. It must show, in one repo:
a multimodal LLM pipeline, an agent graph, guardrails (deterministic validation),
human-in-the-loop, honest evals with real numbers, and a cross-platform client.
It also connects to Kanishk's day job (LLM document validation at Reva Consultants).

## What it does
Upload an invoice (photo or PDF page) → structured, validated JSON.
If every check passes, the invoice is auto-approved; otherwise it goes to a review
queue where a person fixes fields and approves. A dashboard shows totals and the
eval accuracy.

## Goals
- Works end to end locally: backend + Android app + web app.
- Runs with no API key in **demo mode** (fake LLM provider returning realistic output),
  and with a Gemini key for real extraction.
- Eval script prints real, reproducible accuracy numbers.
- Clean README with architecture diagram, screenshots slot, eval table.

## Non-goals (for this build)
Auth/users, multi-tenant, payments, iOS, PostgreSQL, cloud deploy (deploy is a
later step the owner does: Render for backend, GitHub Pages for web).

## Anti-goals
- Fake or hand-typed eval numbers.
- API keys in code or committed files.
- Code that compiles only on the author's machine; every part must build from the README.

## Architecture
```
Kotlin Compose Multiplatform app (Android + Web/Wasm)
        │ Ktor client, JSON per contract/openapi.yaml
FastAPI backend
        │
LangGraph: extract ──► validate ──► route ──► (auto_approved | needs_review)
        │                │
 LLM provider       pure-Python rules
 (Gemini | Fake)    (sums, GST math, GSTIN regex, dates)
        │
SQLite (SQLModel) + uploaded files on disk
```

## Repo layout
```
invoice-ai/
  contract/   openapi.yaml, examples/*.json   ← single source of truth
  backend/    FastAPI + LangGraph (uv project), tests/
  evals/      synthetic invoice generator, ground truth, run_evals.py, results.md
  app/        KMP: composeApp (androidMain, wasmJsMain, commonMain)
  docs/       design.md, plan.md
```

## API contract (summary; full in contract/openapi.yaml)
- `GET  /health`
- `POST /invoices` multipart `file` → `Invoice`
- `GET  /invoices?status=` → `Invoice[]`
- `GET  /invoices/{id}` → `Invoice`
- `PATCH /invoices/{id}` body: partial `fields` → `Invoice` (re-validated)
- `POST /invoices/{id}/approve` → `Invoice`
- `GET  /stats` → totals, counts by status, latest eval accuracy
- `GET  /invoices/export.xlsx?status=` → Excel workbook (sheets "Invoices" + "Line items"), added in contract 1.1.0

`Invoice`: id, status (`auto_approved|needs_review|approved`), created_at,
fields {vendor_name, vendor_gstin, invoice_number, invoice_date, currency,
line_items[{description, quantity, unit_price, amount}], subtotal, tax_total, total},
field_confidence {field→0..1}, issues [{field, code, message}], model, latency_ms.

## Validation rules (deterministic)
sum(line amounts)=subtotal (±1), subtotal+tax=total (±1), qty×price=amount,
GSTIN format `\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]`, date parseable and not in
the future, required fields present, any confidence < 0.7 on a non-null field → needs_review.

## Evals
Generator renders ~20 synthetic invoices (varied layouts, fonts, GST/no-GST,
some with deliberate math errors) as PNG with ground-truth JSON. `run_evals.py`
reports per-field accuracy, line-item F1, and whether bad invoices were correctly
routed to review. Owner may add real invoices to the same folder.

## App screens
Upload (pick file / camera on Android) → Result (fields, red flags on issues) →
Review queue → Edit + Approve → Dashboard (totals, status counts, eval accuracy).
"Export to Excel" on the Dashboard and the Invoices list (honours the status filter).
Backend base URL configurable (Android emulator default `http://10.0.2.2:8000`).

## Build approach (owner's choice): multiple agent teams
1. **Contract team** writes `contract/` first; a reviewer checks it is complete.
2. **Backend team** (API+storage, LangGraph+LLM, validation+evals) and
   **Frontend team** (KMP scaffold+network, screens, platform pickers+web) build in
   parallel against the contract, each agent owning separate files.
3. **Integration agents** ("communicators") check both sides against the contract,
   run the backend in demo mode, run backend tests + evals, and build Android + Web.
4. **Fix loop** until both builds and all tests pass.

### Approaches considered
- Multi-team, contract-first (picked): fastest wall-clock, contract stops drift.
- One agent sequentially: simpler, ~3× slower.
- Teams without a contract: fast but front/back disagree on JSON — rejected.

## Builder's calls
LLM: Gemini Flash via `google-genai` (free tier, vision). Python deps via uv.
KMP: Kotlin + Compose Multiplatform latest stable, Ktor client, kotlinx.serialization,
FileKit for file picking. JDK: Android Studio's bundled JBR.
