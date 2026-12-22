# InvoiceAI: build plan

Date: 2026-12-22 · Contract: `contract/openapi.yaml` **v1.1.0** · Owner of this file: integration agent (communicators)

This file says who builds what, in which order, and how each part is checked. File lists below
are copied from the authoritative docs. If this file and a design doc disagree, the design doc wins
(`docs/backend-design.md` §11 for `backend/` + `evals/`, `docs/frontend-design.md` §8 for `app/`,
`docs/architecture.md` §9 for the repo root). The contract always wins over every doc.

Ground rules for every role:
- Only create or edit files you own. If you need a change in another role's file, or in the
  contract or a frozen interface, ask the communicator. The communicator **changes the doc first,
  then tells the builders**.
- No API keys in any file. Everything runs and is tested with `LLM_PROVIDER=fake` (no Gemini key
  in this build). Never type eval numbers by hand: only `run_evals.py` writes them.
- Do not `git commit`. The coordinator commits after each phase passes its gate.
- Windows 11, Git Bash or PowerShell. Python 3.12 + uv. JDK = Android Studio JBR:
  `JAVA_HOME="C:\Users\balod\AppData\Local\Programs\Android Studio\jbr"` for every Gradle command.
  Use the Gradle wrapper (no global Gradle). No Docker. First `uv sync` and first Gradle build take
  minutes: run them in the foreground with long timeouts.

---

## 1. Roles and owned files

### Backend (`backend/`, `evals/`)

| Role | Owns (exclusive) |
|---|---|
| **B0: backend Phase-0 bootstrap** (one short agent, runs first) | Creates the Phase-0 files exactly as backend-design §1 and §4: `backend/pyproject.toml` (incl. `openpyxl==3.1.5`), `uv.lock`, `.env.example`, `backend/.gitignore`, every `__init__.py`, `app/core/{config,money,timeutil,exceptions}.py`, `app/schemas.py`, `app/errors.py`, `app/llm/base.py`, `app/graph/state.py`, `app/validation/rules.py` (stubs with the §4.10 signatures, returning `[]`). Runs `uv sync` and the TestClient import gate. **When B0 finishes, ownership passes to B1/B2/B3 as in the next three rows** (B0 does not edit anything afterwards). |
| **B1: API + storage + foundation** | `backend/pyproject.toml`, `uv.lock`, `.env.example`, `.gitignore`, `app/__init__.py`, `app/main.py`, `app/schemas.py`, `app/errors.py`, `app/core/**`, `app/db/**` (incl. `InvoiceRepo.list_all`), `app/services/**` (incl. `export_service.py`, backend-design §8.6), `app/api/**` (incl. the export route), `tests/conftest.py`, `tests/unit/test_money.py`, `test_sniff.py`, `test_storage.py`, `test_stats_service.py`, `tests/api/**` (incl. `test_export.py`) |
| **B2: LangGraph + LLM** | `app/llm/**`, `app/graph/**`, `tests/graph/**`, `tests/unit/test_normalize.py`, `test_imaging.py`, `test_fake_provider.py`, `test_gemini_mapping.py` |
| **B3: validation + evals + contract tests** | `app/validation/**`, `evals/**` (generate.py, metrics.py, run_evals.py, README.md, data/, results.*), `tests/unit/test_rules.py`, `tests/contract/**`, `tests/evals/**` (incl. `tests/evals/conftest.py`) |

Every `__init__.py` belongs to the owner of that package (all empty).

### App (`app/`, Kotlin Compose Multiplatform)

Paths below `commonMain/...` mean `app/composeApp/src/commonMain/kotlin/com/invoiceai/...` (same for androidMain / wasmJsMain).

| Role | Owns (exclusive) |
|---|---|
| **FE-1: scaffold, theme, network** | `app/settings.gradle.kts`, `app/build.gradle.kts`, `app/gradle.properties`, `app/gradle/**`, `app/gradlew*`, `app/.gitignore`, `app/local.properties` (git-ignored, `sdk.dir=C\:\\Users\\balod\\AppData\\Local\\Android\\Sdk`), `app/androidApp/**`, `app/composeApp/build.gradle.kts`, `composeApp/src/commonMain/composeResources/**`, `commonMain/.../App.kt`, `di/**` (`di/AppContainer.kt`, `di/AppStatus.kt`), `platform/Platform.kt` (`defaultBaseUrl`, `startupBaseUrlOverride`, `isWeb`), `platform/ExportSaver.kt` + `androidMain/.../platform/ExportSaverAndroid.kt` + `wasmJsMain/.../platform/ExportSaverWasm.kt`, `data/**` (incl. `InvoiceApi.exportXlsxUrl()` / `downloadExport()`), `domain/**` (incl. `domain/ExportInvoices.kt`), `ui/theme/**`, `ui/preview/SampleData.kt`, `androidMain/.../platform/PlatformAndroid.kt`, `androidMain/.../data/settings/**`, `wasmJsMain/.../main.kt`, `wasmJsMain/.../platform/PlatformWasm.kt`, `wasmJsMain/.../data/settings/**`, `wasmJsMain/resources/**` (`index.html`, `styles.css`), `commonTest/**` for its own code |
| **FE-2: app shell + list screens** | `navigation/**` (Routes, AppNavHost, AppScaffold, TopLevelDestination, `navigation/BrowserNavigation.kt`) + `androidMain/.../navigation/BrowserNavigation.android.kt` + `wasmJsMain/.../navigation/BrowserNavigation.wasmJs.kt`, `ui/screens/home/**`, `ui/screens/invoices/**`, `ui/screens/review/**`, `ui/screens/settings/**`, FE-2 components (`StatusChip`, `DemoBadge`, `MoneyText`, `InvoiceListItem`, `KpiCards`, `StateViews`, `ListDetailLayout`, `ExportExcelButton`). The Export to Excel buttons on Dashboard + Invoices list (frontend-design §3.8). |
| **FE-3: upload, detail/edit/approve, platform pickers** | `ui/screens/upload/**`, `ui/screens/detail/**`, FE-3 components (`ConfidenceBar`, `FieldRow`, `IssueSummaryCard`, `LineItemsTable`, `TotalsBlock`, `OriginalFileCard`, `DropZone`, `PipelineStepper`, `MoneyField`), `platform/FilePlatform.kt` + `androidMain/.../platform/FilePlatformAndroid.kt` + `wasmJsMain/.../platform/FilePlatformWasm.kt` |

### Communicators (integration agents)

| Role | Owns | Job |
|---|---|---|
| **INT-C: contract keeper** | `contract/**`, `docs/**` (incl. this file), repo-root `README.md`, `LICENSE`, root `.gitignore` | The only role that edits the contract and the frozen interfaces (backend-design §4, frontend-design §6). Change the doc first, then notify builders. Collects `requests` from builders and answers them. |
| **INT-BE: backend checker** | nothing (read-only) | Runs the backend gates (section 3), diffs live responses against the contract, files issues to B1/B2/B3. |
| **INT-FE: frontend checker** | nothing (read-only) | Runs the Gradle gates, checks DTOs vs contract examples, checks UI vs `docs/ui-mockups.html`, files issues to FE-1/2/3. |
| **INT-X: cross checker** | nothing (read-only) | Backend running in demo mode + web app: end-to-end flow (upload, review, edit, approve, export). Checks that the JSON and headers the app reads (incl. `Content-Disposition`, `X-Invoice-Count` via CORS) are what the backend sends. |

---

## 2. Phases, order and dependencies

```mermaid
flowchart LR
  P0B[B0 bootstrap<br/>pyproject, uv sync, core, schemas, stubs] --> P1B
  P0F[FE-1 first push<br/>Gradle + wrapper, DTOs, theme, repository iface]
  P0F --> P1F
  subgraph P1B[Phase 1 backend, parallel]
    B1 & B2 & B3
  end
  subgraph P1F[Phase 1 app, parallel]
    FE1[FE-1 rest] & FE2 & FE3
  end
  P1B --> G1[Gate BE]
  P1F --> G2[Gate FE]
  G1 & G2 --> P2[Phase 2 integration<br/>INT-BE, INT-FE, INT-X]
  P2 -->|issues| FIX[Fix loop: owners fix, gates re-run]
  FIX --> P2
  P2 --> DONE[Definition of Done]
```

**Phase 0 (start in parallel, about 20 to 30 min)**
1. **B0**: writes the Phase-0 backend files, runs `uv sync` and the TestClient gate. B1/B2/B3 can
   write code while B0 runs, but only run it after B0 is done.
2. **FE-1 first push**: Gradle files + wrapper 9.8.1, `local.properties`, DTOs (frontend-design §6.3),
   theme API (§6.1), `InvoiceRepository` interface incl. `exportXlsx` / `exportXlsxUrl` (§6.2),
   `ExportFile` / `SaveResult` / `ExportOutcome` / `ExportInvoices` signatures, expect declarations
   in `platform/Platform.kt` and `platform/ExportSaver.kt`, placeholder `App()`. FE-2 creates
   `navigation/AppNavHost.kt` (frozen signature) first. FE-3 creates `UploadScreen`,
   `InvoiceDetailScreen`, `InvoiceDetailPane` stubs first.

**Phase 1 (parallel)**
- B1: db, storage, sniff, InvoiceService, routes (export route declared **before** `/invoices/{id}`),
  `export_service.py`, api tests. Uses a stub pipeline until B2 lands, then the real pipeline + FakeProvider.
- B2: imaging, normalize, prompt, schema, FakeProvider, GeminiProvider (mock-tested only), nodes, build.py.
- B3: rules + tests, `evals/generate.py` (exposes `main(argv=None)`), data (20 invoices), metrics,
  `run_evals.py`, `tests/evals/conftest.py` (puts `evals/` on `sys.path`), contract tests.
- FE-1: ApiClient, InvoiceApi (incl. `downloadExport`), repository impl, SettingsStore actuals,
  AppContainer/AppStatus, ExportSaver actuals (FileKit `openFileSaver` on Android, `FileKit.download` on web),
  formatters, commonTest.
- FE-2: scaffold, navigation, Home (with Export button), Invoices list (filter chips + Export action),
  Review, Settings.
- FE-3: Upload/Processing, Detail/Edit/Approve, camera + drop target.

**Interface points (who waits on whom)**
- B1 → B2: `InvoicePipeline.run`, `PipelineResult`, `make_provider`, `normalize_scalar`.
- B1/B2 → B3: `validate_invoice`, `route_status`. B3 → B1/B2: `evals/data/*.json` format.
- FE-2/FE-3 → FE-1: theme API, repository, DTOs, `ExportInvoices`. FE-2 → FE-3: the three entry composables.
- App ↔ backend: only through the contract. Nothing in `app/` may depend on backend code.

**Phase 2 (integration)**: INT-BE, INT-FE, INT-X run section 3 and file issues. **Fix loop** until
every gate passes.

---

## 3. Verification commands (exact)

All backend commands run from `C:/invoice/invoice-ai/backend` with `LLM_PROVIDER=fake`.
Git Bash: `export LLM_PROVIDER=fake`; PowerShell: `$env:LLM_PROVIDER = "fake"`.

### Contract (INT-C, after any contract edit)
Save this as `validate_contract.py` in your scratchpad (not in the repo) and run it from anywhere:
```bash
uv run --no-project --with openapi-spec-validator --with jsonschema --with pyyaml --with rfc3339-validator \
  python validate_contract.py C:/invoice/invoice-ai
```
```python
import json, sys, pathlib, yaml
from openapi_spec_validator import validate
from jsonschema import Draft202012Validator
root = pathlib.Path(sys.argv[1]); spec = yaml.safe_load((root / "contract/openapi.yaml").read_text(encoding="utf-8"))
validate(spec); print("openapi.yaml valid, version", spec["info"]["version"])
m = {"invoice_auto_approved.json": "Invoice", "invoice_needs_review.json": "Invoice", "invoice_list.json": "Invoice[]",
     "stats.json": "Stats", "error_unsupported_file.json": "Error", "patch_request.json": "InvoicePatch"}
ok = True
for f in sorted((root / "contract/examples").glob("*.json")):
    n = m[f.name]; ref = {"$ref": f"#/components/schemas/{n.rstrip('[]')}"}
    schema = ({"type": "array", "items": ref} if n.endswith("[]") else ref) | {"components": spec["components"]}
    errs = list(Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)
                .iter_errors(json.loads(f.read_text(encoding="utf-8"))))
    print(f.name, "OK" if not errs else errs[0].message); ok &= not errs
paths = list(spec["paths"]); assert paths.index("/invoices/export.xlsx") < paths.index("/invoices/{id}")
sys.exit(0 if ok else 1)
```
B3's `tests/contract/` does the same checks inside pytest.

### B0 gate
```bash
uv sync
uv run python -c "from fastapi.testclient import TestClient; import openpyxl; print('ok')"
```
(`app.main` exists only after B1; B1 repeats the full gate:
`uv run python -c "from fastapi.testclient import TestClient; from app.main import create_app"`.)

### Each backend builder (own suites while working)
```bash
uv run pytest tests/api tests/unit/test_money.py tests/unit/test_sniff.py tests/unit/test_storage.py tests/unit/test_stats_service.py   # B1
uv run pytest tests/api/test_export.py                                                                                          # B1 export
uv run pytest tests/graph tests/unit/test_normalize.py tests/unit/test_imaging.py tests/unit/test_fake_provider.py tests/unit/test_gemini_mapping.py  # B2
uv run pytest tests/unit/test_rules.py tests/contract tests/evals                                                               # B3
uv run ruff check .
```

### Gate BE (INT-BE)
```bash
uv sync
uv run ruff check .
uv run pytest                                          # whole suite green, 0 failures, 0 errors
uv run python ../evals/run_evals.py --provider fake    # completes; writes evals/results.fake.json + .md only
git -C .. status --short evals/results.json            # must show NO change (fake runs never write results.json)
```
Uvicorn smoke (demo mode, no `.env`):
```bash
uv run uvicorn app.main:app --host 127.0.0.1 --port 8000      # run in background, then:
curl -s http://127.0.0.1:8000/health                          # {"status":"ok","version":"1.1.0","demo_mode":true,"model":"fake"}
curl -s -F "file=@../evals/data/inv_001.png" http://127.0.0.1:8000/invoices        # 201 Invoice JSON
curl -s "http://127.0.0.1:8000/invoices?limit=5"                                    # Invoice[]
curl -s http://127.0.0.1:8000/stats                                                 # Stats
curl -s -D - -o invoices.xlsx "http://127.0.0.1:8000/invoices/export.xlsx"          # 200, xlsx content-type, Content-Disposition, X-Invoice-Count
curl -s -o /dev/null -w "%{http_code}\n" "http://127.0.0.1:8000/invoices/export.xlsx?status=bogus"   # 422
curl -s -D - -o /dev/null -H "Origin: http://localhost:8080" "http://127.0.0.1:8000/invoices/export.xlsx"  # access-control-expose-headers has Content-Disposition, X-Invoice-Count
uv run python -c "import openpyxl; wb=openpyxl.load_workbook('invoices.xlsx'); print(wb.sheetnames, wb['Invoices'].max_row, wb['Line items'].max_row)"
```
Stop the server you started (by its PID) and delete the downloaded `invoices.xlsx` after the smoke test.
Each live JSON body is also validated against the contract (B3's `test_live_responses.py` covers this
in-process; INT-BE spot-checks the running server).

### Each frontend builder / Gate FE (INT-FE), from `C:/invoice/invoice-ai/app`
```bash
export JAVA_HOME="C:\Users\balod\AppData\Local\Programs\Android Studio\jbr"
./gradlew --version                                  # wrapper 9.8.1 on the JBR
./gradlew :androidApp:assembleDebug                  # -> androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :composeApp:wasmJsBrowserDistribution      # -> composeApp/build/dist/wasmJs/productionExecutable/
./gradlew :composeApp:testAndroidHostTest            # commonTest on the JVM host (DTOs vs contract/examples, money, PatchBuilder, export URL/headers)
./gradlew :composeApp:allTests                       # optional: also runs wasm tests (needs a headless browser)
```
PowerShell equivalent: `$env:JAVA_HOME = "C:\Users\balod\AppData\Local\Programs\Android Studio\jbr"; .\gradlew.bat …`.
If the task name `testAndroidHostTest` does not exist in this AGP version, run `./gradlew :composeApp:tasks --all`
and use the listed Android host / JVM unit-test task; record the name here.

### Cross check (INT-X)
1. Backend in demo mode (`uvicorn` as above, `--host 0.0.0.0`), web app via
   `./gradlew :composeApp:wasmJsBrowserDevelopmentRun` (http://localhost:8080).
2. In the browser: upload `evals/data/inv_002.png` (a needs_review sample) → red fields → edit total →
   Save (issues cleared) → Approve → dashboard counts change.
3. Invoices list → filter "Needs review" → Export to Excel → file `invoices-YYYYMMDD.xlsx` downloads,
   snackbar "Exported N invoices" with N = rows in that filter; Dashboard Export downloads all.
4. Compare screens with `docs/ui-mockups.html` (tokens, chips, button placement).
5. Android: `./gradlew :androidApp:installDebug` on an emulator if one is available (optional in this build;
   `assembleDebug` is the required gate).

---

## 4. Definition of Done

Backend
- [ ] `uv run pytest` green (incl. `tests/api/test_export.py`, `tests/contract/**`, `tests/evals/**`); `uv run ruff check .` clean.
- [ ] Server starts with no `.env` (demo mode); `/health` returns `version: "1.1.0"`, `demo_mode: true`.
- [ ] `run_evals.py --provider fake` completes and writes only `results.fake.*`; no hand-written numbers anywhere.
- [ ] `GET /invoices/export.xlsx` returns a valid workbook (sheets "Invoices" + "Line items", bold frozen header,
      money formats, autofilter) for all / filtered / empty DB; bad status → 422 envelope; CORS exposes
      `Content-Disposition` and `X-Invoice-Count`.
- [ ] Every path + method in `contract/openapi.yaml` exists in `app.openapi()` and vice versa.

App
- [ ] `./gradlew :androidApp:assembleDebug` and `./gradlew :composeApp:wasmJsBrowserDistribution` succeed from a clean checkout with the JBR.
- [ ] commonTest green: DTOs decode every `contract/examples/*.json`; money formatting; PatchBuilder; export URL + header parsing.
- [ ] Screens match `docs/ui-mockups.html`: Dashboard (with Export to Excel), Upload, Detail, Edit, Review, Invoices list (filter chips + Export), Settings.
- [ ] With the backend in demo mode: upload → review → edit → approve → export works on web (and on Android when an emulator is available).

Repo
- [ ] Contract validates (openapi-spec-validator + examples with jsonschema).
- [ ] No API key or secret in any file; `.env` git-ignored; `evals/results.fake.*` and `evals/results.partial.*` git-ignored.
- [ ] Root `README.md` (quick start in demo mode, architecture diagram, eval table filled only from a real run, Excel export mentioned) and `LICENSE` (MIT) exist.
- [ ] Every role's `requests` are answered (done or explicitly declined) in section 5.

---

## 5. Status notes / open requests

### Build status (2026-12-22)

Built:
- Contract 1.1.0 (`contract/openapi.yaml` + examples).
- Backend: FastAPI + LangGraph pipeline (prepare → extract → validate → route), SQLite storage, review/edit/approve,
  stats, Excel export, demo mode with the fake provider; `evals/` harness.
- App: Kotlin Compose Multiplatform, Android + web (wasmJs): Dashboard, Upload/Processing, Detail/Edit/Approve,
  Review queue, Invoices list with filters, Settings, Excel export.
- Font licences: `LICENSE-fonts` (Inter, JetBrains Mono, SIL OFL 1.1).

Tests (run 2026-12-22):
- Backend: `cd backend && uv run pytest -p no:cacheprovider -o addopts="" -q` → 381 passed, 1 skipped.
- App: `./gradlew :composeApp:allTests` (from `app/`, JBR as JAVA_HOME) → 92 tests passed on the Android host target and 92 on wasmJs browser (0 failures, 0 skipped).

Left:
- Real Gemini eval run (`evals/run_evals.py` with a real key). No accuracy numbers exist yet; the README eval table
  stays empty until that run.
- Deploy: backend host and the GitHub Pages web build (`?api=` pointing at it).

- 2026-12-22: Contract bumped to 1.1.0 (Excel export). Docs updated: design.md, architecture.md,
  backend-design.md (§1 openpyxl 3.1.5, §8.3 route, §8.6 workbook spec, §10 test notes + `test_export.py`),
  frontend-design.md (§3.8 export flow, §6.2/6.4/6.5 interfaces, §8 ownership), ui-mockups.html
  (Dashboard Export button, Invoices list frame, Settings frame).
- Open: root `.gitignore` must add `evals/results.fake.*` and `evals/results.partial.*` (architecture §9) — INT-C.
