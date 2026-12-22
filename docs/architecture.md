# InvoiceAI — architecture

Date: 2026-12-22 · Status: refines `docs/design.md` (does not change it) · Contract: `contract/openapi.yaml` v1.1.0 (1.1.0 adds `GET /invoices/export.xlsx`)

This document is the system-level view (context, containers, flows, deployment, NFRs) for the
backend team, the frontend team and the integration ("communicator") agents.

Precedence when documents disagree:
1. `contract/openapi.yaml` (JSON shapes, status codes, lifecycle) — **always wins**.
2. `docs/backend-design.md` — authoritative for everything under `backend/` and `evals/`
   (package layout, pipeline, config/env names, DB schema, versions).
3. `docs/frontend-design.md` — authoritative for everything under `app/`
   (Gradle/toolchain, module layout, screens, networking, platform code).
4. This file — summarises the above; if it contradicts 2 or 3, this file is the bug.

---

## 1. System context

```mermaid
flowchart LR
    user([Reviewer / owner])
    subgraph Clients["Kotlin Compose Multiplatform app (one codebase)"]
        android["Android app<br/>(emulator or phone)"]
        web["Web app<br/>(wasmJs in browser)"]
    end
    backend["InvoiceAI backend<br/>FastAPI + LangGraph<br/>(uvicorn :8000)"]
    gemini[("Google Gemini API<br/>Flash, vision<br/>(only when GEMINI_API_KEY set)")]
    db[("SQLite<br/>backend/data/invoiceai.db")]
    files[("Upload dir<br/>backend/data/uploads/yyyy/mm/")]
    evals[["evals/run_evals.py<br/>writes evals/results.json"]]

    user -->|pick file / camera, edit, approve| android
    user -->|pick / drop file, edit, approve| web
    android -->|HTTP JSON + multipart<br/>Ktor client| backend
    web -->|fetch via Ktor Js engine<br/>CORS| backend
    backend -->|generateContent image + prompt<br/>JSON response| gemini
    backend -->|SQLModel| db
    backend -->|write/read bytes| files
    evals -->|in-process InvoicePipeline<br/>(same code as the API)| backend
    backend -->|GET /stats reads| evals
```

Trust boundaries: the app is untrusted input (files, PATCH bodies). Gemini output is
untrusted input (parsed into Pydantic, never `eval`'d, never trusted for status — status is
decided by deterministic Python rules only).

---

## 2. Containers and components

### 2.1 Backend (`backend/`, Python 3.12, uv project, package `app`)

Full layout, interfaces and owners: **`docs/backend-design.md` §2, §4, §11**. Summary:

```mermaid
flowchart TB
    subgraph API["app/api/ (FastAPI routers, sync def)"]
        r_health["routes/health.py<br/>GET /health"]
        r_inv["routes/invoices.py<br/>POST/GET/PATCH /invoices, /export.xlsx, /approve, /file"]
        r_stats["routes/stats.py<br/>GET /stats"]
    end
    errors["app/errors.py<br/>ApiError + handlers → Error envelope<br/>(overrides FastAPI 422) + catch-all 500 middleware"]
    subgraph Services["app/services/"]
        svc["invoice_service.py<br/>upload / list / get / patch / approve"]
        stats["stats_service.py<br/>aggregates + reads evals/results.json"]
        sniff["sniff.py<br/>magic-byte MIME"]
        storage["storage.py<br/>FileStore: UPLOAD_DIR/yyyy/mm/{id}.{ext}"]
        export["export_service.py<br/>openpyxl workbook (Invoices + Line items)"]
    end
    subgraph Graph["app/graph/ (LangGraph)"]
        build["build.py<br/>build_graph, InvoicePipeline, PipelineResult"]
        nodes["nodes/<br/>prepare, extract (+after_extract), validate, route"]
        state["state.py<br/>InvoiceState TypedDict"]
        imaging["imaging.py<br/>PDF p1 → PNG (pypdfium2), downscale (Pillow)"]
        normalize["normalize.py<br/>normalize_output, normalize_scalar"]
    end
    subgraph LLM["app/llm/"]
        iface["base.py<br/>LLMProvider: extract(ExtractionRequest) → ExtractionResult"]
        gem["gemini.py<br/>GeminiProvider (google-genai, sync client)"]
        fake["fake.py<br/>FakeProvider (deterministic)"]
        factory["factory.py<br/>make_provider(settings)"]
    end
    rules["app/validation/rules.py<br/>pure rules → list[Issue]"]
    subgraph Data["app/db/"]
        models["models.py<br/>InvoiceRow (table invoice)"]
        repo["repo.py<br/>InvoiceRepo"]
        session["session.py<br/>engine, WAL, create_all"]
    end
    core["app/core/<br/>config (Settings), money, timeutil, exceptions"]

    r_inv --> svc
    r_stats --> stats
    r_inv --> export
    svc --> sniff
    svc --> storage
    svc --> build
    svc --> rules
    svc --> repo
    build --> nodes
    nodes --> imaging
    nodes --> normalize
    nodes --> iface
    nodes --> rules
    factory --> gem
    factory --> fake
    gem -.implements.-> iface
    fake -.implements.-> iface
    repo --> models
    repo --> session
    stats --> repo
```

Rules for the backend builders (details in backend-design.md):

- `app/validation/rules.py` is **pure**: `validate_invoice(fields, confidence, extraction_errors, *, today, threshold) -> list[Issue]`. No I/O, no LLM. Used by the graph's `validate` node **and** by PATCH re-validation in `InvoiceService`, so both paths give identical issues.
- Status rules from the contract live in `InvoiceService` (upload: `route_status(issues)`; PATCH: issues → `needs_review`, none → unchanged; approve: 409 if already `approved`).
- Routes are sync `def` (FastAPI runs them in its threadpool). The pipeline is compiled **once** in `create_app` (`InvoicePipeline.__init__`) and run with `graph.invoke`. Gemini uses the **sync** client (`client.models.generate_content`); retry backoff uses `time.sleep` (safe in a threadpool worker).
- Money: `Decimal` internally, quantized half-up to 2 dp, serialised as a JSON number (contract "Money").

### 2.2 App (`app/`, Kotlin Compose Multiplatform, Android + wasmJs)

**See `docs/frontend-design.md` §4 (structure, architecture, DI, navigation), §6 (frozen module
contracts, networking, expect/actual) and §8 (ownership). It is authoritative for `app/`.**

Summary: two Gradle modules — `composeApp` (KMP library: Android via
`com.android.kotlin.multiplatform.library` + `wasmJs`; all UI, ViewModels, data layer) and a thin
`androidApp` (`com.android.application`, `MainActivity`, manifest, network security config).
MVVM with `StateFlow<UiState>`, manual `AppContainer`, Ktor 3 (OkHttp on Android, Js engine on
wasm), kotlinx.serialization DTOs mirroring the contract, FileKit picking, Coil 3 images.

Cross-cutting rules (consistent with frontend-design.md):

- The app never decides `status`. Edit mode may show **non-authoritative** client hints
  (`ClientChecks`); the server's `issues` replace them after PATCH, and after every PATCH/approve
  the app replaces local state with the response body.
- PATCH bodies are built by `PatchBuilder` as a `JsonObject` with only changed keys; clearing a
  field sends `null`; `line_items` (if changed) is sent whole with all four keys per item, `[]`
  never `null` (frontend-design §6.4).
- Every non-2xx body is parsed as the `Error` envelope → `UiError` (frontend-design §2.3).
- Timeouts: upload request **120 s**, other calls **30 s** (see §7.1 for why).
- Base URL: Android default `http://10.0.2.2:8000`; web default from `?api=` query param, else the
  stored value, else `http://<page hostname>:8000`; user-overridable in Settings and persisted
  (frontend-design §6.5). No build-time generated config.

---

## 3. Sequence diagrams

### 3.1 Upload → extract → validate → route (happy path, Gemini)

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant A as App (Android/Web)
    participant API as routes/invoices
    participant S as InvoiceService
    participant G as InvoicePipeline (LangGraph)
    participant L as GeminiProvider
    participant V as validation/rules.py
    participant FS as FileStore
    participant DB as SQLite

    U->>A: pick file (or camera / drop)
    A->>API: POST /invoices multipart file=...
    API->>S: upload(file_name, bytes)
    S->>S: read ≤ 10 MiB + 1 (413), empty (400), sniff magic bytes (415)
    S->>G: run(file_bytes, mime, file_name)
    G->>G: prepare: PDF page 1 → PNG (pypdfium2, ~144 dpi) / image → RGB PNG ≤ 2048 px (400 corrupt_file)
    G->>L: extract(ExtractionRequest)
    L-->>G: ExtractionResult(data: dict, model)
    G->>G: normalize_output (dates, currency, GSTIN upper, money 2 dp)
    G->>V: validate_invoice(fields, confidence, extraction_errors, today)
    V-->>G: issues = []
    G->>G: route: issues empty → auto_approved
    G-->>S: PipelineResult
    S->>FS: save UPLOAD_DIR/yyyy/mm/{id}.{ext}
    S->>DB: INSERT invoice row (latency_ms measured in service)
    API-->>A: 201 Invoice + Location: /invoices/{id}
    A-->>U: Detail screen (green "Auto-approved")
```

### 3.2 Review edit → re-validate → approve

```mermaid
sequenceDiagram
    autonumber
    actor U as Reviewer
    participant A as App
    participant API as FastAPI
    participant S as InvoiceService
    participant V as validation/rules.py
    participant DB as SQLite

    A->>API: GET /invoices?status=needs_review&limit=200
    API-->>A: 200 Invoice[] (newest first; app shows oldest first)
    U->>A: open invoice, fix "total", save
    A->>API: PATCH /invoices/{id} {"fields":{"total":2360.0}}
    API->>S: patch(id, patch)
    S->>DB: load row
    alt status == approved
        S-->>A: 409 invalid_state
    end
    S->>S: normalize_scalar on patched scalars → merge → InvoiceFields.model_validate<br/>field_confidence[key] = 1.0 for patched keys
    S->>V: validate_invoice(merged, confidence, remaining extraction_errors, today)
    V-->>S: issues (maybe [])
    S->>S: issues → needs_review; none → status unchanged
    S->>DB: UPDATE fields, confidence, issues, status, updated_at
    API-->>A: 200 Invoice (issues now empty, still needs_review)
    U->>A: tap Approve
    A->>API: POST /invoices/{id}/approve
    API->>S: approve(id) (409 if already approved)
    S->>DB: status=approved, approved_at=now, updated_at=now
    API-->>A: 200 Invoice (approved)
```

Note: PATCH never moves an invoice to `auto_approved` — a human must call `/approve` (contract).

### 3.3 Demo mode (no API key, FakeProvider)

```mermaid
sequenceDiagram
    autonumber
    participant Boot as create_app
    participant F as llm/factory.py
    participant API as FastAPI
    participant G as InvoicePipeline
    participant Fake as FakeProvider

    Boot->>F: settings.resolved_provider (LLM_PROVIDER=auto and no GEMINI_API_KEY → fake)
    F-->>Boot: FakeProvider(evals_dir/data, FAKE_LATENCY_MS)
    Note over API: GET /health → {"status":"ok","demo_mode":true,"model":"fake"}
    API->>G: run(upload)
    G->>Fake: extract(ExtractionRequest)
    Fake->>Fake: lookup sha256(original uploaded bytes) in eval ground-truth index,<br/>then file-name stem, else CANNED[sha256 % 3]
    Fake-->>G: ExtractionResult(data, model="fake")
    G->>G: normalize → validate → route (identical code path)
    G-->>API: PipelineResult
```

FakeProvider contract (full spec: backend-design §5.9):
- Deterministic: same uploaded bytes → same output (tests rely on this). It hashes the
  **original uploaded bytes** (`ExtractionRequest.original_bytes` / `sha256`), not the rendered PNG,
  so uploading an `evals/data/*.png` file hits its ground truth.
- Index of `evals/data/*.json` ground truth first, then file-name stem, else one of 3 canned
  invoices (#0 = `contract/examples/invoice_auto_approved.json`, #1 USD auto-approved,
  #2 = `contract/examples/invoice_needs_review.json`), so a demo shows both outcomes.
- No failure switches: retry/failure behaviour is tested with in-test `FlakyProvider` /
  `AlwaysFailProvider` classes (backend-design §10).
- Same `LLMProvider` interface, so no `if demo:` branches outside `llm/factory.py`.

### 3.4 Error path: LLM error or bad output → retry → 502

```mermaid
sequenceDiagram
    autonumber
    participant API as FastAPI
    participant S as InvoiceService
    participant G as InvoicePipeline
    participant L as LLMProvider

    API->>S: upload
    S->>G: run(...)
    G->>L: extract (attempt 1, LLM_TIMEOUT_S = 25 s)
    alt retryable: timeout / network / 408 / 429 / 5xx / empty or non-JSON-object output
        L-->>G: LLMError(retryable=True)
        G->>G: sleep 1 s, attempt 2; sleep 2 s, attempt 3 (LLM_MAX_ATTEMPTS = 3)
    else non-retryable: 400 / 401 / 403 / 404 (bad key, model not found, safety block)
        L-->>G: LLMError(retryable=False) → stop immediately
    end
    alt an attempt succeeds
        G-->>S: PipelineResult (normal validate + route)
    else retries used up, or non-retryable
        G-->>S: ExtractionFailedError(reason, attempts)
        S-->>API: 502 extraction_failed, details {attempts, reason}
        Note over S: nothing is stored: no row, no file
    end
```

A **single** unusable value inside an otherwise valid JSON object (e.g. `"total": "abc"`) is not
a failure: that field becomes `null` and an `extraction_failed` issue with `field` = that key is
added, so the invoice is stored as `needs_review` (backend-design §5.2, §5.4).

---

## 4. LangGraph state machine

**`docs/backend-design.md` §5 is authoritative for the pipeline.** Summary:

```mermaid
stateDiagram-v2
    [*] --> prepare
    prepare --> extract : PNG ready (CorruptFileError raised out of invoke → 400)
    extract --> validate : after_extract = "validate" (fields parsed + normalised)
    extract --> extract : after_extract = "retry" (retryable error, attempts < LLM_MAX_ATTEMPTS)
    extract --> [*] : after_extract = "fail" (non-retryable or attempts exhausted → ExtractionFailedError → 502)
    validate --> route
    route --> [*] : status = auto_approved | needs_review
```

- 4 nodes: `prepare`, `extract` (self-loop via the `after_extract` conditional edge returning
  `validate` / `retry` / `fail`), `validate`, `route`. Normalisation happens **inside**
  `extract_node` (`normalize_output`); there are no separate parse/normalise/mark_failed nodes.
- State: `InvoiceState` TypedDict (backend-design §4.8) with Pydantic `InvoiceFields` / `Issue`
  values, `attempts`, `error`, `error_retryable`, `extraction_errors`.
- `LLM_MAX_ATTEMPTS` (env, default 3 total calls), `LLM_TIMEOUT_S` (env, default 25 s per call),
  backoff `LLM_BACKOFF_BASE_S * 2**(attempt-1)` = 1 s, 2 s.
- `latency_ms` is measured by `InvoiceService` around `pipeline.run` (backend-design §8.3).
- No checkpointer (each upload is one short synchronous run). Nodes are plain sync functions.

---

## 5. Data flow and where data lives

```mermaid
flowchart LR
    up[/"upload bytes"/] -->|size check + sniff| pipe[/"InvoicePipeline (memory)"/]
    pipe -->|rasterise in memory| png[/"PNG ≤ 2048 px (memory only)"/]
    png -->|HTTPS| gem[(Gemini)]
    gem -->|JSON object| pipe
    pipe -->|on success only| disk[("UPLOAD_DIR/yyyy/mm/{id}.{ext}")]
    pipe -->|on success only| db[("DB_URL → backend/data/invoiceai.db<br/>table invoice")]
    db -->|Invoice JSON| app[App]
    disk -->|GET /invoices/{id}/file| app
    ev[("evals/results.json")] -->|latest_eval| stats["GET /stats"]
    db -->|"GET /invoices/export.xlsx?status=<br/>(openpyxl, in memory)"| xlsx[/"invoices-YYYYMMDD.xlsx"/]
    xlsx -->|web: browser download · Android: FileKit save| app
```

Excel export (contract 1.1.0, backend-design §8.6, frontend-design §3.8): one GET returns a
workbook with sheets "Invoices" and "Line items" for the current status filter; nothing is
written to disk on the server. The route is declared before `/invoices/{id}`.

### 5.1 SQLite schema

Authoritative: backend-design §7.1. One table `invoice` (SQLModel `InvoiceRow`): `id` (uuid4 str
PK), `status` (indexed), `created_at` (indexed, naive UTC), `updated_at`, `approved_at`,
`file_name`, `mime_type` (sniffed), `file_path` (relative to `UPLOAD_DIR`, posix, never exposed),
`file_size`, `file_sha256`, JSON columns `fields`, `field_confidence`, `issues`,
`extraction_errors`, plus `model`, `latency_ms`. Composite index `(status, created_at)`.

Engine from `DB_URL` (default `sqlite:///data/invoiceai.db`, relative to `backend/`),
`check_same_thread=False`, `PRAGMA journal_mode=WAL` on connect, `create_all` at startup (no
Alembic in v1; schema change = delete the dev DB). Tests use a temp `DB_URL` and `UPLOAD_DIR`.

File-name sanitising (backend-design §7.4): basename, control chars removed, anything not
`[A-Za-z0-9._ -]` → `_`, max 200 chars; empty → `upload.{ext}`. The stored path is derived from
the id and sniffed type only.

### 5.2 Files and retention

| Data | Location | Retention |
|---|---|---|
| Uploaded originals | `UPLOAD_DIR` (default `backend/data/uploads/`, gitignored) | Kept until deleted by hand (delete `backend/data/` to reset). No automatic retention in v1. |
| Invoice rows | `DB_URL` (default `backend/data/invoiceai.db`) | Same as above. |
| Rasterised PNG | memory only | Request lifetime. |
| Data sent to Gemini | Google | Free tier: Google may use prompts to improve products. **Do not upload real invoices with personal data on the free tier**; README says so. Paid tier: not used for training per Google terms. |
| Eval fixtures | `evals/data/*.png`, `evals/data/*.json` | Committed (synthetic, no real PII). |
| Eval results | `evals/results.json`, `evals/results.md` (real provider, full dataset only); `results.partial.*`, `results.fake.*` git-ignored | Overwritten by each full real run. |
| Logs | stdout | Not persisted locally; Render keeps its own log window. |

On Render free tier the disk is ephemeral: DB and uploads vanish on redeploy/restart. That is
acceptable for a demo (non-goal: persistence in cloud); README states it.

---

## 6. Deployment views

### 6.1 Local dev (the target for this build)

```mermaid
flowchart LR
    subgraph PC["Windows 11 dev machine"]
        be["uv run uvicorn app.main:app<br/>--host 0.0.0.0 --port 8000 --reload<br/>(in backend/)"]
        wasm["Gradle :composeApp:wasmJsBrowserDevelopmentRun<br/>dev server :8080"]
        browser["Browser → http://localhost:8080"]
        subgraph emu["Android emulator"]
            apk["androidApp debug APK"]
        end
    end
    browser -->|http://localhost:8000<br/>CORS origin localhost:8080| be
    apk -->|http://10.0.2.2:8000<br/>(emulator alias for host loopback)| be
    be -->|only if GEMINI_API_KEY| gem[(Gemini API)]
```

Commands (README must contain exactly these, PowerShell):

```powershell
# backend
cd backend; uv sync; Copy-Item .env.example .env   # leave GEMINI_API_KEY empty for demo mode
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
# app (JAVA_HOME = Android Studio JBR)
$env:JAVA_HOME = "$env:LOCALAPPDATA\Programs\Android Studio\jbr"
cd app; .\gradlew.bat :androidApp:installDebug                  # emulator running
.\gradlew.bat :composeApp:wasmJsBrowserDevelopmentRun            # serves :8080
```

- Physical Android phone on the same Wi-Fi: set the base URL in app Settings to
  `http://<PC LAN IP>:8000`. Cleartext is handled by two network security configs
  (frontend-design §6.5): `androidApp/src/main/res/xml/network_security_config.xml` allows
  cleartext only to `10.0.2.2`, `localhost`, `127.0.0.1`; `androidApp/src/debug/res/xml/network_security_config.xml`
  overrides it in **debug builds only** with `base-config cleartextTrafficPermitted="true"`.
  `usesCleartextTraffic` is not used.
- `--host 0.0.0.0` is needed for the phone case; `127.0.0.1` is fine for emulator + web.

### 6.2 Later: Render (backend) + GitHub Pages (web) — owner does this step

```mermaid
flowchart LR
    gh["GitHub repo"] -->|Actions: gradlew :composeApp:wasmJsBrowserDistribution| pages["GitHub Pages<br/>https://&lt;user&gt;.github.io/invoice-ai/"]
    gh -->|auto deploy, rootDir=backend| render["Render web service<br/>uv sync; uv run uvicorn app.main:app --host 0.0.0.0 --port $PORT"]
    pages -->|HTTPS fetch, CORS| render
    render --> gem[(Gemini)]
    phone["Android APK"] -->|HTTPS| render
```

| Setting | Where | Value |
|---|---|---|
| `GEMINI_API_KEY` | Render env (secret) | real key; empty = demo mode |
| `GEMINI_MODEL` | Render env | `gemini-flash-latest` (default; pin e.g. `gemini-3.8-flash` for evals) |
| `CORS_ORIGINS` | Render env | `https://<user>.github.io` (origin only, no path) |
| `DB_URL` | Render env | `sqlite:////tmp/invoiceai/invoiceai.db` (ephemeral) |
| `UPLOAD_DIR` | Render env | `/tmp/invoiceai/uploads` (ephemeral) |
| Web base URL | runtime | open `https://<user>.github.io/invoice-ai/?api=https://invoice-ai.onrender.com` once; the app stores it (frontend-design §6.5) |
| Android base URL | runtime | Settings screen (default `http://10.0.2.2:8000`) |
| Wasm on Pages | `wasmJsBrowserDistribution` output → `gh-pages` | Pages serves `.wasm` with `application/wasm`; no special headers needed |

Env names are exactly those of `Settings` in backend-design §4.1 (`extra="ignore"` means a
misspelt variable is silently ignored — copy names from `.env.example`).

Render free instances sleep: first request can take ~30-60 s. The 30 s non-upload timeout covers
most wake-ups; the app shows "Can't reach the server" with Retry otherwise.

---

## 7. Non-functional requirements

### 7.1 Latency targets (P50 / P95 on a laptop; `latency_ms` = pipeline wall time measured in the service)

| Operation | Demo mode | Gemini Flash |
|---|---|---|
| POST /invoices (1 image, no retry) | < 100 ms / < 300 ms (`FAKE_LATENCY_MS=50`) | ~3-6 s / < 12 s |
| POST /invoices worst case (all retries) | n/a | ≈ `LLM_MAX_ATTEMPTS × LLM_TIMEOUT_S + backoff` = 3 × 25 + 1 + 2 ≈ **78 s (+ prepare) ≈ 80 s** |
| GET /invoices (≤ 200 rows), GET /stats | < 50 ms | < 50 ms |
| GET /invoices/export.xlsx (≤ 1,000 invoices) | < 1 s | < 1 s (no LLM) |
| PATCH (re-validate) / approve | < 50 ms | < 50 ms (no LLM) |
| App cold start → dashboard visible | Android < 2 s, Web < 4 s (wasm download) | same |

Client upload timeout is **120 s** (> 80 s server worst case), so the client never gives up while
the server is still going to store the invoice (which would cause a duplicate on retry). Other
calls use 30 s. The contract's POST /invoices description states the ~85 s bound.

### 7.2 Cost per invoice (Gemini API, checked 2026-12-22 on ai.google.dev/gemini-api/docs/pricing)

Prices for `gemini-3.8-flash` (what `gemini-flash-latest` resolved to on 2026-12-22) paid tier:
about **$0.75 / 1M input tokens** and **$3.75 / 1M output tokens (incl. thinking)** through
2026-12-31, rising to about **$1.50 / $7.50** from 2027-01-01. Free tier: free of charge (rate
limited; data may be used by Google).

Estimate per invoice: input ≈ 1,100 image tokens + 900 prompt/schema tokens ≈ 2,000;
output ≈ 600 JSON + up to ~1,000 thinking (thinking level set `low`, backend-design §5.8) ≈ 1,600.

| Scenario | Cost / invoice | 1,000 invoices |
|---|---|---|
| Through 2026-12-31 | about $0.0015 + $0.0060 ≈ **$0.0075** | about $7.5 |
| From 2027-01-01 | about **$0.015** | about $15 |
| Worst case (all 3 attempts billed) | ×3 | ×3 |
| Free tier / demo mode | $0 | $0 |

Cheaper option if needed: `gemini-3.5-flash-lite` (about $0.30 / $2.50 per 1M) — switch with
`GEMINI_MODEL`, re-run evals, compare accuracy before changing the default.

### 7.3 Security

- **Secrets**: `GEMINI_API_KEY` only from env / `backend/.env` (gitignored). `.env.example` committed with empty value. `Settings` uses `SecretStr`; never logged or put in error messages. `/health` exposes `model` and `demo_mode`, never the key.
- **Upload limits**: `UploadFile.file.read(MAX + 1)` → 413 above 10 MiB. MIME from magic bytes: PNG, JPEG `FF D8 FF`, WEBP `RIFF....WEBP`, PDF `%PDF-` → else 415 (declared Content-Type ignored). Pillow `Image.MAX_IMAGE_PIXELS = 50_000_000` and `DecompressionBombWarning` promoted to an error (→ 400 `corrupt_file`); PDF: render page 1 only.
- **Paths**: stored file name is `{uuid}.{ext}` derived from the sniffed type; the user file name is metadata only (sanitised), and `path_for` refuses paths outside `UPLOAD_DIR`.
- **Model output**: treated as data; normalised and validated by Pydantic with the contract `maxLength`s; status decided only by Python rules.
- **Prompt injection via invoice text**: the model has no tools and the output is schema-constrained; worst case is wrong field values, which validation + review catch.
- **CORS**: explicit origin list from `CORS_ORIGINS`; `*` is meant for demo mode only — if `*` is configured while the provider is `gemini`, the backend logs a warning at startup (backend-design §8.1). `allow_credentials=False`; methods GET, POST, PATCH, OPTIONS; exposed headers `Location`, `Content-Disposition`, `X-Invoice-Count` (export filename + count readable by the web app). 500 responses also carry CORS headers (catch-all middleware inside CORSMiddleware).
- **No auth, no rate limit** (non-goal; a 429 code is not in the contract `ErrorCode`). Known gap, stated in README: do not expose the backend publicly with a paid key without adding auth or a rate limit.
- **PII in logs**: never log field values, raw model output, file bytes or file names; log ids, sizes, mime, status, issue codes, latency.

### 7.4 Observability (v1 scope)

- Stdlib `logging` (configured in `create_app`, level `INFO`), one line per upload from
  `InvoiceService`: `pipeline_done invoice_id=… model=… attempts=… status=… issue_codes=[…] latency_ms=…`,
  and one warning line per `extraction_failed` (attempts, reason — no key, no content).
  Uvicorn's access log covers requests.
- `latency_ms` stored per invoice; `/stats.avg_latency_ms` surfaces it in the dashboard.
- Optional later (not in v1, no owner): `structlog` JSON logs, `X-Request-ID` middleware,
  LangSmith tracing (`langsmith` package + `LANGSMITH_*` env vars).
- Evals: `evals/run_evals.py` writes `results.json` (contract `EvalSummary` keys + detail,
  `dataset_sha256`, `git_commit`, `provider`) and `results.md`; `/stats.latest_eval` reads
  `EVALS_DIR/results.json` (default `<repo>/evals`) — backend-design §9.4.

### 7.5 Failure modes

| Failure | Detection | Behaviour | User sees |
|---|---|---|---|
| No `GEMINI_API_KEY` | factory at startup (`LLM_PROVIDER=auto`) | FakeProvider, `demo_mode=true` | "DEMO" badge in app |
| `LLM_PROVIDER=gemini` without key | factory at startup | startup fails with a clear `RuntimeError` | backend does not start |
| Invalid / revoked key, model not found, safety block | google-genai 400/401/403/404 | non-retryable → no retry, nothing stored | 502 `extraction_failed` "The AI couldn't read this invoice" + server message |
| Gemini timeout (> `LLM_TIMEOUT_S`), network error, 408/429/5xx | exception in `GeminiProvider.extract` | retry up to 3 attempts (1 s, 2 s backoff), then nothing stored | 502 `extraction_failed` (Retry button) |
| Model returns empty text / not a JSON object | `GeminiProvider` / `normalize_output` | same as above (retryable) | same as above |
| One field unreadable (e.g. `"total": "abc"`) | `normalize_output` | field → null + `extraction_failed` issue for that key | 201, `needs_review`, flag on that field |
| Model returns valid JSON with wrong numbers | validation rules | `needs_review` with specific issues | red flags on fields |
| Model low confidence on a non-null field | `low_confidence` rule (< 0.7) | `needs_review` | amber flag on field |
| File > 10 MiB | size check | 413 `file_too_large` | "File is over 10 MB" |
| Not png/jpeg/webp/pdf | magic bytes | 415 `unsupported_file_type` | "Unsupported file" |
| Corrupt image / encrypted PDF / decompression bomb | Pillow / pypdfium2 error in `prepare` | 400 `corrupt_file`, nothing stored | "We couldn't read that file" |
| Upload file deleted from disk | `GET /file` | 404 `file_missing` | placeholder in app |
| PATCH / approve on approved invoice | service | 409 `invalid_state` | buttons hidden; snackbar if raced |
| Bad body / params | FastAPI validation | 422 `validation_error` (envelope) | inline form error |
| Unhandled exception | catch-all middleware | 500 `internal_error` with CORS headers | "Something went wrong" |
| `evals/results.json` missing or malformed | `stats_service` | `latest_eval: null`, warning log | "Evals not run yet" |
| Backend unreachable / Render asleep | Ktor exception / timeout | Retry + Open settings | "Can't reach the server" |
| CORS misconfigured on web | browser blocks; Ktor sees a generic fetch failure | same as unreachable | message mentions `CORS_ORIGINS` on web only |

---

## 8. Tech choices

Exact pins live in **backend-design §1** (`backend/pyproject.toml`) and **frontend-design §5.1**
(`app/gradle/libs.versions.toml`); versions checked 2026-12-22. Summary and reasons:

### Backend (backend-design §1 is authoritative)

| Choice | Version | Reason |
|---|---|---|
| Python | 3.12 | Installed; supported by every dependency. |
| uv | installed | Fast, lockfile (`uv.lock` committed), reproducible from README. |
| fastapi | 0.168.4 | API + auto OpenAPI to diff against `contract/`. |
| uvicorn | 0.58.0 | ASGI server, `--reload` for dev. |
| python-multipart | 0.0.37 | Required by FastAPI for `UploadFile`. |
| pydantic / pydantic-settings | 2.14.4 / 2.16.4 | Schemas = contract; typed env config with `SecretStr`. |
| sqlmodel | 0.0.51 | SQLite with zero setup. |
| langgraph | 1.3.5 | Explicit state machine with conditional retry edge; job-relevant skill. |
| google-genai | 3.12.0 | Official Gemini SDK, `response_schema` JSON mode, vision. (Its HTTP layer is `httpx2`.) |
| Gemini model | `gemini-flash-latest` (env `GEMINI_MODEL`); evals pin `gemini-3.8-flash` | Alias never breaks; pinned id for reproducible evals. |
| pypdfium2 | 5.16.0 | Pure-wheel PDF rasteriser on Windows (no Poppler). |
| pillow | 13.0.0 | Image decode/resize, bomb guard, eval generator. |
| pytest / httpx (dev) | 9.2.0 / **0.28.1** | Tests; httpx < 0.29 is what Starlette 1.11's TestClient declares. |
| jsonschema, rfc3339-validator, pyyaml, openapi-spec-validator, ruff (dev) | see backend-design §1 | Contract tests, lint. |

Not used in v1: structlog, langsmith, reportlab, faker, pytest-asyncio, `uvicorn[standard]`.

### App (frontend-design §5 is authoritative)

| Choice | Version | Reason |
|---|---|---|
| Kotlin (KMP, Compose compiler, serialization plugins) | 2.5.0 | Latest stable; Kotlin/Wasm stable. |
| Compose Multiplatform | 1.13.0 | One UI for Android + wasmJs. |
| Material 3 (`org.jetbrains.compose.material3:material3`) | 1.13.0 — versioned separately from CMP; see frontend-design §5.1 | Design system, dark mode. |
| Android Gradle Plugin | 9.4.1 | Newest AGP inside KGP 2.5.0's tested range (8.8.2–9.4.1). |
| Gradle (wrapper) | 9.8.1 | Newest Gradle supported by KGP 2.5.0; wrapper only. |
| JDK | Android Studio JBR (OpenJDK 25) | Already installed; bytecode target 17. |
| Android SDK | compileSdk 36, targetSdk 36, minSdk 24 | 36 installed. |
| Ktor client (core, content-negotiation, json, logging, okhttp, js) | 3.6.3 | Multiplatform HTTP incl. wasmJs. |
| kotlinx-serialization-json / coroutines | 1.13.0 / 1.11.0 | DTOs, StateFlow. |
| FileKit | 0.17.1 | One picker API for Android (incl. camera) and web. |
| Coil 3 (+ ktor3 network) | 3.7.0 | Show the original file. |
| lifecycle-viewmodel-compose / navigation-compose (JetBrains KMP) | 2.11.0 / 2.10.0 | KMP ViewModel; type-safe routes + browser history. |
| DI | none (manual `AppContainer`) | 6 screens; Koin is not worth the setup time. |

---

## 9. Repo layout and ownership

```
invoice-ai/
├── README.md                     # quick start (demo mode in 3 commands), architecture diagram, eval table
├── LICENSE                       # MIT
├── .gitignore                    # .env, backend/data/, .venv, build/, .gradle/, local.properties, evals/results.fake.*, evals/results.partial.*
├── contract/                     # SINGLE SOURCE OF TRUTH: openapi.yaml, README.md, examples/*.json
├── docs/
│   ├── design.md                 # approved high-level design
│   ├── architecture.md           # this file
│   ├── backend-design.md         # authoritative for backend/ and evals/
│   ├── frontend-design.md        # authoritative for app/
│   ├── ui-mockups.html           # visual approval page
│   ├── plan.md                   # build plan / status notes
│   └── screenshots/              # README images (owner adds)
├── backend/                      # tree: backend-design §2
│   ├── pyproject.toml, uv.lock, .env.example   # LLM_PROVIDER, GEMINI_API_KEY, GEMINI_MODEL, GEMINI_THINKING_LEVEL,
│   │                                           # LLM_MAX_ATTEMPTS, LLM_TIMEOUT_S, FAKE_LATENCY_MS, DB_URL, UPLOAD_DIR,
│   │                                           # CORS_ORIGINS, MAX_UPLOAD_MB, CONFIDENCE_THRESHOLD
│   ├── data/                     # gitignored: invoiceai.db, uploads/
│   ├── app/                      # main.py, schemas.py, errors.py, core/, db/, services/, api/, llm/, graph/, validation/
│   └── tests/                    # unit/, graph/, api/, contract/, evals/
├── evals/                        # generate.py, metrics.py, run_evals.py, README.md, data/, results.json, results.md
└── app/                          # tree: frontend-design §4
    ├── settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/ (libs.versions.toml, wrapper 9.8.1), gradlew*
    ├── androidApp/               # MainActivity, AndroidManifest.xml, src/main + src/debug network_security_config.xml
    └── composeApp/               # commonMain (UI, VMs, data, domain), androidMain, wasmJsMain, commonTest
```

Ownership for parallel teams (no two agents edit the same file):
- Backend: **B1** (API + storage + foundation), **B2** (LangGraph + LLM), **B3** (validation +
  evals + contract tests) — exact file lists in backend-design §11.
- App: **FE-1** (scaffold, theme, network), **FE-2** (shell + list screens), **FE-3** (upload,
  detail/edit, platform pickers) — exact file lists in frontend-design §8.
- Integration agent / communicators: own the repo-root `README.md`, `LICENSE`, root `.gitignore`
  and `docs/plan.md` (build plan + status notes). They are also the only role that edits
  `contract/**` and the frozen interfaces in `docs/backend-design.md` §4 / `docs/frontend-design.md` §6,
  always **change the doc first, then notify the affected builders**. Read-only elsewhere; file
  issues to owners. Contract tests (`backend/tests/contract/**`) belong to B3.
