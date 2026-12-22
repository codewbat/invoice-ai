# InvoiceAI — frontend design (Kotlin Compose Multiplatform: Android + Web/Wasm)

Date: 2026-12-22 · Refines `docs/design.md` (sections "App screens", "Build approach").
Contract: `contract/openapi.yaml` (v1.1.0; 1.1.0 adds `GET /invoices/export.xlsx`, see 3.8) is the only source of truth for JSON. If this doc
and the contract disagree, the contract wins and this doc is the bug.
Visual approval page: `docs/ui-mockups.html`.

---

## 0. TL;DR for builders

- One shared UI module `composeApp` (KMP library: Android via `com.android.kotlin.multiplatform.library` + `wasmJs`), one thin
  `androidApp` module (AGP 9 requires the split). Web entry point lives in `composeApp/src/wasmJsMain`.
- MVVM: `ViewModel` + `StateFlow<UiState>`; events go up as function calls, state comes down.
- Manual DI (`AppContainer`), no Koin. Navigation: `org.jetbrains.androidx.navigation` type-safe routes.
- Ktor 3 client (OkHttp on Android, Js engine on wasm), kotlinx.serialization DTOs mirroring the contract 1:1.
- Coil 3 to show the original file from `GET /invoices/{id}/file`. FileKit 0.17 for picking + Android camera.
- No kotlinx-datetime, no icon library, no settings library: small hand-written helpers (sections 6.6, 7).
- Brand: "Ledger" indigo + emerald/amber/blue status system, Inter font, tabular numbers, 16 dp cards.

---

## 1. Visual direction

Calm, dense, trustworthy, like a modern Indian fintech back-office app (think Razorpay
dashboard / Zoho Books, not a tutorial). Rules:

1. White/near-black surfaces, one strong accent (indigo). Colour is reserved for **status and problems**.
2. Numbers are the hero: money right-aligned, tabular figures, `₹` with Indian digit grouping (`₹1,84,250.50`).
3. Flat cards with a 1 dp outline instead of shadows. Elevation only for the FAB and bottom sheets.
4. Every problem is shown where it is: a red field outline plus the issue message under that field.
5. AI is honest: every extracted field shows its confidence; demo mode is always visible as a badge.

### 1.1 Palette

Material 3 `ColorScheme` mapping. Hex values are final; builders copy them into `ui/theme/Color.kt`.

| M3 role | Light | Dark |
|---|---|---|
| primary | `#4F46E5` | `#A5B4FC` |
| onPrimary | `#FFFFFF` | `#1E1B4B` |
| primaryContainer | `#E0E7FF` | `#3730A3` |
| onPrimaryContainer | `#1E1B4B` | `#E0E7FF` |
| secondary | `#0F766E` | `#5EEAD4` |
| onSecondary | `#FFFFFF` | `#042F2E` |
| secondaryContainer | `#CCFBF1` | `#134E4A` |
| onSecondaryContainer | `#042F2E` | `#CCFBF1` |
| tertiary | `#B45309` | `#FCD34D` |
| onTertiary | `#FFFFFF` | `#451A03` |
| tertiaryContainer | `#FEF3C7` | `#78350F` |
| onTertiaryContainer | `#451A03` | `#FEF3C7` |
| error | `#DC2626` | `#F87171` |
| onError | `#FFFFFF` | `#450A0A` |
| errorContainer | `#FEE2E2` | `#7F1D1D` |
| onErrorContainer | `#7F1D1D` | `#FEE2E2` |
| background | `#F7F8FA` | `#0B0F17` |
| onBackground | `#0F172A` | `#E5E7EB` |
| surface | `#FFFFFF` | `#111827` |
| onSurface | `#0F172A` | `#E5E7EB` |
| surfaceVariant | `#EEF0F4` | `#1F2937` |
| onSurfaceVariant | `#475569` | `#94A3B8` |
| surfaceContainerLowest | `#FFFFFF` | `#0B0F17` |
| surfaceContainerLow | `#FAFBFC` | `#0F1521` |
| surfaceContainer | `#F1F5F9` | `#161D2B` |
| surfaceContainerHigh | `#E9EDF3` | `#1E2636` |
| surfaceContainerHighest | `#E2E8F0` | `#273043` |
| outline | `#CBD5E1` | `#334155` |
| outlineVariant | `#E2E8F0` | `#1F2937` |
| inverseSurface | `#1E293B` | `#E5E7EB` |
| inverseOnSurface | `#F1F5F9` | `#111827` |
| inversePrimary | `#A5B4FC` | `#4F46E5` |
| scrim | `#000000` | `#000000` |

Dark theme follows the system (`isSystemInDarkTheme()`); Settings has a System / Light / Dark override.
No dynamic colour (brand must look identical on Android and web).

### 1.2 Status and semantic colours (`ExtendedColors`, provided via `LocalExtendedColors`)

| Token | Meaning | Light fg / bg | Dark fg / bg | Icon | Label |
|---|---|---|---|---|---|
| `autoApproved` | `auto_approved` | `#047857` / `#D1FAE5` | `#6EE7B7` / `#064E3B` | `AppIcons.AutoAwesome` | "Auto-approved" |
| `needsReview` | `needs_review` | `#B45309` / `#FEF3C7` | `#FCD34D` / `#78350F` | `AppIcons.Warning` | "Needs review" |
| `approved` | `approved` (human) | `#1D4ED8` / `#DBEAFE` | `#93C5FD` / `#1E3A8A` | `AppIcons.CheckCircle` | "Approved" |
| `issue` | field has an issue | border `#DC2626`, fill `#FEF2F2` | border `#F87171`, fill `#2A1215` | `AppIcons.Error` | — |
| `confHigh` | confidence ≥ 0.85 | `#10B981` | `#34D399` | — | — |
| `confMid` | 0.70 ≤ c < 0.85 | `#F59E0B` | `#FBBF24` | — | — |
| `confLow` | c < 0.70 (backend threshold) | `#EF4444` | `#F87171` | — | — |
| `demo` | demo-mode badge | `#7C3AED` / `#EDE9FE` | `#C4B5FD` / `#3B0764` | `AppIcons.Science`* | "DEMO" |
| `track` | confidence bar track | `#E2E8F0` | `#273043` | — | — |

\* `Science` = flask icon; if path data is unavailable use `AppIcons.AutoAwesome`.

Status is never colour-only: chip = icon + text label (accessibility).

### 1.3 Typography

Font: **Inter** (SIL OFL 1.1), static TTFs, bundled as Compose resources:
`composeApp/src/commonMain/composeResources/font/inter_regular.ttf, inter_medium.ttf, inter_semibold.ttf, inter_bold.ttf`
and **JetBrains Mono** Medium `jetbrains_mono_medium.ttf` for GSTIN / invoice numbers / ids.

Source: Inter 4.x release zip from `github.com/rsms/inter/releases` (`extras/ttf/Inter-*.ttf`),
JetBrains Mono from `github.com/JetBrains/JetBrainsMono/releases` (`fonts/ttf/JetBrainsMono-Medium.ttf`).
Rename to lowercase_snake (Compose resources require it). **Fallback rule:** if fonts are not yet
present, `AppTypography` must still compile using `FontFamily.Default` (keep font loading in one
function `interFamily()`), so the build never depends on the files. Inter contains `₹` (U+20B9);
the web canvas has no system font fallback, so **on web the bundled font is required** for `₹` to
render; if it is missing, `formatMoney` prefixes `INR ` instead of `₹` on wasm (`isWeb`, the top-level `expect val` in `com.invoiceai.platform`, 6.5).

Type scale (sp, line height sp, weight). `fontFeatureSettings = "tnum"` on every style used for money.

| M3 style | Size/LH | Weight | Use |
|---|---|---|---|
| displaySmall | 34/42 | SemiBold, tnum, letterSpacing -0.5 | KPI totals (₹1,84,250.50) |
| headlineMedium | 28/36 | SemiBold, tnum | Invoice total on detail |
| headlineSmall | 22/30 | SemiBold | Screen titles (large top bar) |
| titleLarge | 20/28 | SemiBold | Section headers on web |
| titleMedium | 16/24 | SemiBold | Card titles, vendor name in list |
| titleSmall | 14/20 | Medium | Field group headers |
| bodyLarge | 16/24 | Regular | Inputs |
| bodyMedium | 14/20 | Regular | Default body |
| bodySmall | 12/16 | Regular | Issue messages, helper text |
| labelLarge | 14/20 | SemiBold | Buttons |
| labelMedium | 12/16 | Medium, letterSpacing 0.2 | Field labels, chips |
| labelSmall | 11/16 | SemiBold, letterSpacing 0.6, UPPERCASE in UI | Overlines ("SUBTOTAL"), badges |

Mono style `AppTypeScale.mono` = JetBrains Mono Medium 13/18, used for GSTIN, invoice no., model id.

### 1.4 Spacing, shape, elevation, motion

- Spacing tokens (`ui/theme/Spacing.kt`, object `Space`): `xxs 2, xs 4, sm 8, md 12, lg 16, xl 24, xxl 32, xxxl 48` (dp).
  Screen horizontal padding: 16 dp phone, 24 dp web. Card inner padding 16 dp. List row height ≥ 72 dp.
- Shapes (`Shapes`): extraSmall 6 (chips inside tables), small 8 (status chips, badges), medium 12 (buttons, text fields),
  large 16 (cards, panes), extraLarge 24 (bottom sheets, upload drop zone).
- Buttons: height 48 dp, shape medium (12 dp), not pill. Primary = filled indigo, secondary = outlined.
- Elevation: cards 0 dp + 1 dp `outlineVariant` border. FAB 3 dp. Bottom sheet 1 dp tonal.
- Touch targets ≥ 48 dp. Max content width on web: 1280 dp, centred.
- Motion: 200 ms `FastOutSlowInEasing` for state swaps (`AnimatedContent`), 120 ms for chip colour,
  confidence bars animate width from 0 on first show (600 ms). Respect "reduce motion" not available on wasm: keep motions short.

### 1.5 Icon set

No icon library dependency (material-icons-extended stopped at 1.7.3 and its old klibs are a Kotlin/Wasm
ABI risk). `ui/theme/AppIcons.kt` builds `ImageVector`s from Material Icons (Apache-2.0) path data with
`ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(d), fill = SolidColor(Color.Black)).build()`,
cached in `lazy`. Required icons and path data:

| Name | Path `d` |
|---|---|
| Home | `M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z` |
| List | `M3,13h2v-2H3v2zM3,17h2v-2H3v2zM3,9h2V7H3v2zM7,13h14v-2H7v2zM7,17h14v-2H7v2zM7,7v2h14V7H7z` |
| Inbox | `M19,3H4.99c-1.11,0 -1.98,0.89 -1.98,2L3,19c0,1.1 0.88,2 1.99,2H19c1.1,0 2,-0.9 2,-2V5c0,-1.11 -0.9,-2 -2,-2zM19,15h-4c0,1.66 -1.35,3 -3,3s-3,-1.34 -3,-3H4.99V5H19v10z` |
| Settings | `M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z` |
| Upload | `M9,16h6v-6h4l-7,-7 -7,7h4zM5,18h14v2H5z` |
| Camera | `M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,8.8a3.2,3.2 0,1 0,0 6.4a3.2,3.2 0,1 0,0 -6.4z` |
| Description | `M14,2H6c-1.1,0 -1.99,0.9 -1.99,2L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z` |
| CheckCircle | `M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM10,17l-5,-5 1.41,-1.41L10,14.17l7.59,-7.59L19,8l-9,9z` |
| Warning | `M1,21h22L12,2 1,21zM13,18h-2v-2h2v2zM13,14h-2v-4h2v4z` |
| Error | `M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-2h2v2zM13,13h-2V7h2v6z` |
| AutoAwesome | `M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z` |
| ArrowBack | `M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z` |
| Edit | `M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z` |
| Refresh | `M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z` |
| Add | `M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z` |
| Close | `M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z` |
| Delete | `M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z` |
| Download | `M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z` (Material "file_download"; Export to Excel) |
| ChevronRight | `M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z` (added during build) |
| Expand | `M7,14H5v5h5v-2H7v-3zM5,10h2V7h3V5H5v5zM17,17h-3v2h5v-5h-2v3zM14,5v2h3v3h2V5h-5z` (added during build) |
| ArrowDropDown | `M7,10l5,5 5,-5z` (added during build) |

Icons tint via `Icon(imageVector, contentDescription, tint = …)`; the black fill is replaced by the tint.

---

## 2. Navigation map and screens

### 2.1 Destinations

Top-level (bottom bar on phone, navigation rail on wide): **Home**, **Invoices**, **Review** (badge =
`by_status.needs_review`), **Settings**. Upload is a primary action (FAB on Home/Invoices, rail FAB on wide).

```mermaid
flowchart LR
  Home[Home / Dashboard] -->|FAB Upload| Upload
  Invoices[Invoices list] -->|FAB Upload| Upload
  Upload -->|pick / camera / drop| Processing
  Processing -->|201 Invoice| Detail[Invoice detail]
  Processing -->|error| Upload
  Home -->|tap recent row| Detail
  Home -->|"Review N" card| Review[Review queue]
  Invoices -->|tap row| Detail
  Review -->|tap row| Detail
  Detail -->|Edit| Edit[Edit mode]
  Edit -->|Save = PATCH| Detail
  Detail -->|Approve = POST approve| Detail
  Settings -->|Test = GET /health| Settings
  Home -->|Export to Excel| XLSX[[invoices-YYYYMMDD.xlsx]]
  Invoices -->|Export to Excel, current filter| XLSX
```

Type-safe routes (`navigation/Routes.kt`, all `@Serializable`):

```kotlin
@Serializable data object HomeRoute
@Serializable data class InvoicesRoute(val status: String = ALL) { // contract status value or ALL
    companion object { const val ALL = "all" }
}
@Serializable data object ReviewRoute
@Serializable data object SettingsRoute
@Serializable data object UploadRoute
@Serializable data class InvoiceRoute(val id: String)               // detail (+ edit mode inside)
```

Build note: `status` is a non-null `String` defaulting to `"all"` because a null argument shows as `?status=null` in the
web URL; `AppNavHost` maps `"all"` back to "no filter".

Edit is a **mode of the detail screen**, not a route (same ViewModel, keeps unsaved edits, simpler two-pane).
Processing is a **state of the Upload screen**, not a route (no back-stack entry for a transient state).

### 2.2 Adaptive layout

`AppScaffold` measures with `BoxWithConstraints`:

| Width | Class | Chrome | List screens (Invoices, Review) |
|---|---|---|---|
| < 600 dp | Compact (phones) | `NavigationBar` bottom, FAB | Single pane; row tap navigates to `InvoiceRoute` |
| 600–839 dp | Medium | `NavigationRail` left | Single pane, wider rows |
| ≥ 840 dp | Expanded (web, tablets) | `NavigationRail` + rail FAB "Upload" | **Two-pane list-detail**: list 400 dp fixed, detail fills; selection is VM state, no navigation; empty detail shows "Select an invoice" |

On Expanded the Invoice detail itself is also two columns: original image (left, 45%) beside fields (right).
On Compact the image is a 220 dp collapsible card on top ("Original" with expand to full-screen viewer).

Expanded two-pane implementation: `ListDetailLayout(list: @Composable () -> Unit, detail: @Composable () -> Unit)`
custom `Row` (no material3-adaptive dependency). Detail pane uses the same `InvoiceDetailContent` composable
as the phone route, keyed by selected id. Back on Android in two-pane clears selection first.
Keying is mandatory: `InvoiceDetailPane` wraps its body in `key(id) { … }` and creates its VM with
`viewModel(key = "invoice-detail-$id") { InvoiceDetailViewModel(id, container.repository) }` — without the key the
list's `NavBackStackEntry` returns the cached VM of the first selected invoice.

### 2.3 Shared UI states

Every screen VM exposes `StateFlow<XUiState>`. Shared helpers (FE-2 owns `ui/components/StateViews.kt`):

- **Loading**: skeleton shimmer cards (not a centred spinner) for lists/dashboard; `LinearProgressIndicator` under top bar for refreshes.
- **Empty**: `EmptyState(icon, title, body, action?)` centred, illustration = 64 dp icon in a 96 dp tinted circle.
- **Error**: `ErrorState(error: UiError, onRetry)`; network errors add a secondary "Open settings" button.
- **Snackbar** for transient results ("Saved", "Approved", "Couldn't approve: …").
- **Per-field `extraction_failed` issue** (201 response, not an error): an issue with
  `code == "extraction_failed"` and `field` = a key (e.g. `total`, `line_items[0].amount`) is shown like
  any other field issue (red outline + message; the value is `null` → "—"); Edit stays enabled. If a
  server ever sends `extraction_failed` with `field == null`, `IssueSummaryCard` shows it at invoice
  level (all fields "—", Edit enabled).

`UiError` mapping (domain, FE-1) from the contract's `Error.error.code` (contract `details` for
422 is `{"errors":[{"loc":[...],"msg":"...","type":"..."}]}`; for 502 `{"attempts","reason"}`):

| code / cause | Title shown | Body |
|---|---|---|
| network failure / timeout | "Can't reach the server" | "Check that the backend is running at {baseUrl}." + Open settings. On web (`isWeb`) append " If it is running, check that CORS_ORIGINS on the server includes this page's origin." (a CORS-blocked response is indistinguishable from a network error in the browser) |
| `missing_file`, `empty_file` | "That file is empty" | server message |
| `corrupt_file` | "We couldn't read that file" | "Try a clearer photo or another PDF." |
| `file_too_large` | "File is over 10 MB" | "Compress it or upload one page." |
| `unsupported_file_type` | "Unsupported file" | "Use PNG, JPG, WEBP or PDF." |
| `extraction_failed` (HTTP 502) | "The AI couldn't read this invoice" | server message + **Retry** kept (transient failures can succeed; nothing was stored, so retrying never duplicates) |
| `not_found`, `file_missing` | "Invoice not found" | — |
| `invalid_state` | "Already approved" | "Approved invoices can't be edited." |
| `validation_error` | "Some values are invalid" | if `details` is a `JsonObject` with an `errors` `JsonArray`: `errors[0].msg` + " (" + `errors[0].loc` joined with "." + ")"; else `error.message` |
| `internal_error` / unknown | "Something went wrong" | server message |

---

## 3. Screens (wireframe, components, states, actions, API)

Sample data used everywhere (also in mockups and `@Preview`s): Kaveri Electricals (Bengaluru), Blue Ocean
Supplies (contract example), Sharma Office Supplies (Jaipur), Annapurna Caterers (Pune), Zenith Cloud
Services LLP (Delhi). Previews use `SampleData.kt` (FE-1) built from `contract/examples/*.json`.

### 3.1 Home / Dashboard — `HomeRoute`

```
┌──────────────────────────────────┐
│ InvoiceAI                 [DEMO] │  top bar; DEMO chip only if /health demo_mode
│ Overview · 22 Dec 2026 [⤓ Export to Excel] │  subtitle + ExportExcelButton (compact outlined, right)
│ ┌──────────────────────────────┐ │
│ │ TOTAL PROCESSED (INR)        │ │  KpiHeroCard (primary gradient #4F46E5→#4338CA)
│ │ ₹1,84,250.50                 │ │  displaySmall, white
│ │ 11 invoices · + USD 1,200.00 │ │  other currencies listed small
│ └──────────────────────────────┘ │
│ ┌────────┐┌────────┐┌────────┐   │  StatusCountCard x3 (tap → Invoices filtered)
│ │⚡ 7    ││⚠ 3     ││✓ 2     │   │
│ │Auto    ││Review  ││Approved│   │
│ └────────┘└────────┘└────────┘   │
│ ┌──────────────────────────────┐ │  ReviewCallout (only if needs_review>0)
│ │ 3 invoices need your review →│ │  → ReviewRoute
│ └──────────────────────────────┘ │
│ MODEL QUALITY (latest eval)      │  EvalCard: 3 metric rings/bars
│ Field acc 93% | Line F1 89% | Routing 95%
│ gemini-flash · 20 invoices · 22 Dec 08:00 UTC
│ Avg latency 2.8 s                │
│ RECENT                    See all│  5 newest InvoiceListItem
│ ▢ Kaveri Electricals  ₹50,150.00 │
│   KE/24-25/1182 · 18 Dec  ⚡Auto │
│ ...                              │
│                           (+ Upload) FAB
├──────────────────────────────────┤
│ Home   Invoices   Review(3)  Settings
└──────────────────────────────────┘
```

- Components: `KpiHeroCard`, `StatusCountCard`, `ReviewCallout`, `EvalCard` (`MetricBar` ×3), `InvoiceListItem`, `DemoBadge`.
- API: `GET /stats` + `GET /invoices?limit=5` in parallel; `GET /health` once at app start (shared `AppStatus` flow in container).
- States: Loading = skeleton of hero + 3 cards + 3 rows. Empty (`invoice_count == 0`) = hero shows ₹0.00 and an
  EmptyState card "No invoices yet — upload your first one" with Upload button; EvalCard shows
  "Evals not run yet. Run `uv run python evals/run_evals.py`" when `latest_eval == null`. Error = ErrorState full screen.
  Pull-to-refresh (`PullToRefreshBox`) on phone; refresh icon button in top bar on web.
- `totals_by_currency`: hero shows INR when present, otherwise the currency with the most invoices (tie → larger total);
  totals are never compared across currencies (`ui/screens/home/HeroCurrency.kt`, build decision). Label = `"TOTAL PROCESSED (${first.currency})"`, where
  currency `"UNKNOWN"` renders as "Unknown currency" and its amount without a symbol; others as "+ USD 1,200.00" line.
  If empty → label "TOTAL PROCESSED", value ₹0.00.
- Avg latency: `avg_latency_ms` → "2.8 s" (≥1000 ms) or "57 ms"; null → "—".
- **Export to Excel** (3.8): compact `ExportExcelButton` at the right end of the subtitle row (web: in the page header
  row next to the refresh button). Exports **all** invoices (no filter on the dashboard). Disabled when
  `stats.invoice_count == 0`.

### 3.2 Invoices list — `InvoicesRoute(status)`

```
┌──────────────────────────────────┐
│ Invoices                 ⤓  ⟳    │  ⤓ = Export to Excel (IconButton, tooltip/contentDescription)
│ [All][Needs review][Auto][Approved]  FilterChip row (single select)
│ ┌──────────────────────────────┐ │
│ │▢ Kaveri Electricals ₹50,150.00│ │ InvoiceListItem: leading 40dp tile with
│ │  KE/24-25/1182 · 18 Dec 2026 │ │ vendor initials (or doc icon for PDF);
│ │  ⚡ Auto-approved            │ │ trailing amount (titleMedium, tnum) +
│ └──────────────────────────────┘ │ StatusChip; issue count "2 issues" in red
│  ...                             │
│      (Load more) when page full  │
└──────────────────────────────────┘
```

- API: `GET /invoices?status=&limit=50&offset=` (status omitted for All). "Load more" appends next page when the last page had 50 rows.
- States: Loading skeleton ×6; Empty per filter (e.g. Needs review: "Nothing to review. Nice."; All: "No invoices yet" + Upload button); Error.
- Expanded: two-pane with detail on the right.
- Row title: `vendor_name ?: file_name`; subtitle: `invoice_number ?: "No number"` · formatted `invoice_date ?: created_at date`.
- **Export to Excel** (3.8): phone = `IconButton(AppIcons.Download, contentDescription = "Export to Excel")` in the top app bar
  before refresh; Expanded/web = `ExportExcelButton` (outlined, icon + "Export to Excel") in the list-pane header. Exports the
  **currently selected filter chip** (`All` → no `status` param). Disabled while the list is loading or when the loaded list
  for the filter is empty.

### 3.3 Upload + Processing — `UploadRoute`

```
Idle (phone)                         Idle (web, expanded)
┌──────────────────────────────┐     ┌──────────────────────────────────────────────┐
│ ← Upload invoice             │     │  ┌────────────────────────────────────────┐  │
│ ┌──────────────────────────┐ │     │  │        ⤒  Drop an invoice here         │  │
│ │      ⤒                    │ │     │  │   PNG, JPG, WEBP or PDF · max 10 MB    │  │
│ │ Choose a file             │ │     │  │          [ Browse files ]              │  │
│ │ PNG, JPG, WEBP, PDF ≤10MB │ │     │  └────────────────────────────────────────┘  │
│ └──────────────────────────┘ │     │  dashed 2dp outline, extraLarge radius;      │
│ [📷 Take a photo]  (Android) │     │  while dragging: primary border + container  │
│ Tips: flat, well-lit, whole page │ └──────────────────────────────────────────────┘
└──────────────────────────────┘

Processing                           
┌──────────────────────────────┐
│ ┌──┐ kaveri_1182.jpg  412 KB │  file card with thumbnail (image) or PDF tile
│ └──┘                         │
│ ● Uploading ........ 64%     │  real Ktor onUpload progress on Android; indeterminate on web
│ ○ Extracting fields (AI)     │  PipelineStepper: extract → validate → route
│ ○ Validating (GST, totals)   │  steps after upload advance on a 1.2 s timer
│ ○ Routing                    │  but NEVER complete until the 201 arrives
│ [Cancel]                     │
└──────────────────────────────┘
```

- Components: `DropZone` (common UI, wasm wires real drop events), `PickFileButton` (FileKit), `CameraButton`
  (Android only, `rememberCameraLauncher()` returns null on web → hidden), `SelectedFileCard`, `PipelineStepper`.
  Build note: the demo badge on this screen is the shared `DemoBadgeWithInfo(visible = demoMode)` (`DemoBadge.kt`),
  the same component the scaffold and Settings use, so the info dialog text is in one place.
- Flow: pick/drop/camera → `PickedFile(name, bytes, mimeType)` → client-side check: **size only** (≤ 10 485 760 B, else the
  same UiError as the server's 413, no request). Type is **not** checked client-side: Android content URIs often have
  display names without an extension (or `.heic`); the part is then sent as `application/octet-stream` and the server's
  magic-byte check answers 415 if needed (`PickedFile.mimeType` is a best guess, used for the thumbnail only) → `POST /invoices` multipart
  part `file` → on 201 show a 600 ms "Done · 57 ms · model fake" success tick, then `navigate(InvoiceRoute(id)) { popUpTo(UploadRoute){inclusive=true} }`.
- States: `Idle`, `Dragging` (web), `Selected` (not used; we upload immediately on pick), `Uploading(progress: Float)`,
  `Processing` (bytes sent, awaiting response), `Success(invoice)`, `Failed(UiError)` (card with error + "Try another file" + "Retry").
- Cancel: cancels the coroutine job (Ktor request cancelled) → `Idle`.
- Timeout: upload request **120 s** (backend worst case ≈ 80 s: 3 attempts × `LLM_TIMEOUT_S` 25 s + backoff; contract
  POST /invoices), then `Failed(network)`. All other calls: 30 s.
- Progress: real `onUpload` progress on **Android** (OkHttp). On **web** the Ktor Js (fetch) engine cannot report request
  body progress, so the bar is an indeterminate `LinearProgressIndicator` while uploading (`if (isWeb)`), then the stepper.

### 3.4 Invoice detail / Result — `InvoiceRoute(id)` (view mode)

```
Phone                                   Web expanded (inside detail pane or full route)
┌──────────────────────────────┐        ┌────────────────────┬───────────────────────────────┐
│ ← BOS-0087          ⚠ Needs  │        │  ORIGINAL          │ Blue Ocean Supplies   ⚠ Needs review
│   review                     │        │ ┌────────────────┐ │ BOS-0087 · 01 Dec 2026         │
│ ┌──────────────────────────┐ │        │ │  invoice image │ │ ┌ 2 issues ─────────────────┐ │
│ │ [original image 220dp]  ⤢│ │        │ │  (Coil, fit)   │ │ │ ● total: 2000+360=2360 ≠  │ │
│ └──────────────────────────┘ │        │ │                │ │ │   2630                     │ │
│ ┌ 2 issues need attention ─┐ │        │ │                │ │ │ ● GSTIN confidence 0.55   │ │
│ │ ● Total mismatch …       │ │        │ └────────────────┘ │ └───────────────────────────┘ │
│ │ ● Low confidence: GSTIN  │ │        │ blue_ocean.jpg     │ VENDOR                         │
│ └──────────────────────────┘ │        │ fake · 57 ms       │ Name  Blue Ocean Supplies ▓▓▓▓▓░ 94%
│ VENDOR                       │        │                    │ GSTIN 29AABCB1234C1Z5 ▓▓▓░░ 55% (red)
│ Name   Blue Ocean Supplies   │        │                    │ INVOICE                        │
│        ▓▓▓▓▓▓▓▓▓░ 94%        │        │                    │ No.  BOS-0087    Date 01 Dec 2026
│┌GSTIN──────────────────────┐ │        │                    │ LINE ITEMS (table)             │
││29AABCB1234C1Z5  ▓▓▓▓░ 55% │ │ red    │                    │ Desc        Qty  Rate   Amount │
││⚠ Model confidence 0.55 …  │ │ outline│                    │ Office chair 3  400.00 1,200.00│
│└───────────────────────────┘ │        │                    │ Desk lamp    1  800.00   800.00│
│ INVOICE  No. BOS-0087        │        │                    │ ─────────────────────────────  │
│          Date 01 Dec 2026    │        │                    │ Subtotal            ₹2,000.00  │
│ LINE ITEMS                   │        │                    │ Tax                   ₹360.00  │
│ Office chair  3 × 400  1,200 │        │                    │┌Total               ₹2,630.00┐│ red
│ Desk lamp     1 × 800    800 │        │                    │└⚠ 2000+360 = 2360 ≠ 2630 ────┘│
│ Subtotal          ₹2,000.00  │        │                    │ [ Edit ]        [ ✓ Approve ]  │
│ Tax                 ₹360.00  │        └────────────────────┴───────────────────────────────┘
│┌Total             ₹2,630.00┐ │
│└⚠ 2000+360=2360 ≠ 2630 ────┘ │
├──────────────────────────────┤
│ [ Edit ]        [✓ Approve ] │  sticky bottom action bar (surfaceContainer)
└──────────────────────────────┘
```

- API: `GET /invoices/{id}`; image `GET /invoices/{id}/file` via Coil `AsyncImage(model = "$baseUrl/invoices/$id/file")`
  for image MIME types; for `application/pdf` show `PdfTile` ("PDF · first page was extracted" + "Open original"
  using `LocalUriHandler.current.openUri(url)`). Approve: `POST /invoices/{id}/approve`.
- Components: `StatusChip`, `IssueSummaryCard` (lists all issues; invoice-level issues where `field == null` appear only here;
  tapping an issue scrolls to the field via `BringIntoViewRequester`), `FieldRow(label, value, confidence, issues)`,
  `ConfidenceBar(value)`, `LineItemsTable`, `TotalsBlock`, `OriginalImageCard` (+ `ImageViewerDialog` with pinch/scroll zoom
  using `Modifier.transformable`), `MetaFooter` (file name, model mono, latency, created_at "22 Dec 2026, 09:41 UTC").
- Issue → field mapping: `issue.field` equals a top-level key → that `FieldRow`; `line_items[i].key` → that table cell (red cell
  outline) and message under the row; `line_items` → table header; `null` → summary card only.
- Confidence: `field_confidence[key]` (top-level keys only; line items use the `line_items` key on the table header).
  Build note: a field with no value ("— Not found") shows no confidence bar (nothing to be confident about; `FieldRow.kt`).
- Issue wording (build decision): the frontend owns display text. `ui/components/IssueText.kt` builds it from `Issue.code`
  plus the invoice's current fields (e.g. "Total: 2,981.64 + 149.08 = 3,130.72 ≠ 3,630.72"); the server `Issue.message`
  is only the fallback (field keys replaced by labels, numbers grouped) when the code is unknown or values are missing.
  Missing key → no bar ("not scored"). Bar colour by thresholds in 1.2, percentage text `labelMedium tnum`.
- Field highlight: `issue` colours — 1.5 dp `issue.border` outline, `issue.fill` background, `AppIcons.Error` + bodySmall message in `error` colour.
- Null values render as "—" in `onSurfaceVariant` italic + "Not found" helper.
- Actions & rules:
  - **Edit**: visible when status ≠ `approved`. Enters edit mode.
  - **Approve**: visible when status ≠ `approved`. If issues non-empty → confirm dialog "Approve with 2 open issues? You are overriding the checks."; on 200 snackbar "Approved" and status chip animates to blue.
  - status `approved` → action bar replaced by "Approved by you · 22 Dec 2026, 10:02 UTC" (from `approved_at`).
  - 409 → refresh invoice + snackbar from UiError table.
- States: Loading (skeleton two-column), Error (404 → "Invoice not found" + Back), Success.

### 3.5 Edit + Approve — detail screen, `mode = Edit`

```
┌──────────────────────────────┐
│ ✕ Edit BOS-0087       [Save] │  top bar: Close (discard dialog if dirty), Save (enabled when dirty & valid)
│ Vendor name  [Blue Ocean Supplies ]
│ GSTIN        [29AABCB1234C1Z5    ] ⚠ live hint: format check (same regex as backend)
│ Invoice no.  [BOS-0087           ]
│ Date         [2026-12-01         ]  yyyy-mm-dd, hint "e.g. 2026-11-30"
│ Currency     [INR ▾]               ExposedDropdown INR/USD/EUR/GBP/AED + free text
│ LINE ITEMS                         │
│ ┌ Office chair ───────────── 🗑 ┐ │ each item: description, qty, unit price, amount
│ │ Qty [3] Rate [400.00] Amt [1200.00] ↻ (= qty × rate)
│ └──────────────────────────────┘ │
│ [+ Add line item]                  │
│ Subtotal [2000.00]  Σ lines = 2,000.00 ✓
│ Tax      [360.00 ]                 │
│ Total    [2630.00]  ⚠ subtotal+tax = 2,360.00  [Use 2,360.00]
├──────────────────────────────┤
│ [Save]          [Save & approve] │
└──────────────────────────────┘
```

- Line items: one edit card per line item, all shown (the mockup is cropped after the first card).
- Live client-side hints mirror backend rules (±1.00 tolerance, GSTIN regex, date format, 3-letter currency) so the
  user sees problems before saving. They are hints only; the server's `issues` after PATCH are the truth.
- "Use X" quick-fix chips for subtotal (= Σ amounts), total (= subtotal + tax), line amount (= qty × rate).
- Inputs: numbers use `KeyboardType.Decimal`; parse with `toDoubleOrNull()` after removing `,`; empty → null.
- **Save** → `PATCH /invoices/{id}` with only changed keys (see 6.4 `PatchBuilder`); `line_items` sent whole if any item changed.
  On 200 → leave edit mode, show new issues/status; snackbar "Saved · 0 issues" or "Saved · 1 issue left".
- **Save & approve** → PATCH then `POST /approve` sequentially; if PATCH returns issues, still approve (human override)
  but only after the same confirm dialog as 3.4.
- States: `Editing(draft, dirty, saving=false)`, `Saving`, `SaveFailed(UiError)` (inline banner, draft kept).
- Discard: back/close when dirty → dialog "Discard changes?".

### 3.6 Review queue — `ReviewRoute`

```
┌──────────────────────────────┐
│ Review queue           3 open│
│ Oldest first · fix and approve│
│ ┌──────────────────────────┐ │
│ │ Blue Ocean Supplies ₹2,630│ │ ReviewCard: vendor, total, StatusChip,
│ │ BOS-0087 · 01 Dec 2026    │ │ first 2 issue messages (bodySmall, red bullet),
│ │ ● Total mismatch          │ │ "+1 more"; lowest confidence field chip
│ │ ● GSTIN low confidence 55%│ │ "GSTIN 55%"
│ │            [Review →]     │ │
│ └──────────────────────────┘ │
└──────────────────────────────┘
```

- API: `GET /invoices?status=needs_review&limit=200`; list sorted client-side oldest first (queue semantics).
  The API returns newest first, so the queue shows **at most the 200 newest open items** (enough for a demo); if exactly
  200 come back, show a footer "Showing the 200 newest — see Invoices › Needs review for all".
- No filter chips and no "recently approved" section on this screen (filters live on Invoices, 3.2).
- Empty: big check icon in `approved` colour, "All caught up", "New invoices that fail a check will appear here."
- After approve in two-pane: item animates out (`animateItem()`), next item auto-selected.
- Expanded = two-pane (list + `InvoiceDetailContent`).

### 3.7 Settings — `SettingsRoute`

```
┌──────────────────────────────┐
│ Settings                     │
│ BACKEND                      │
│ Server URL [http://10.0.2.2:8000]
│ [Test connection]  ● Connected · v1.1.0
│ Mode  ┌DEMO┐ Fake provider — no API key set   (or "Live · gemini-flash")
│ [Reset to default]           │
│ APPEARANCE                   │
│ Theme ( System | Light | Dark )  SegmentedButton
│ ABOUT                        │
│ InvoiceAI 1.0 · API 1.1.0 · Built with Kotlin Multiplatform
│ GitHub repo link (LocalUriHandler)
└──────────────────────────────┘
```

- API: `GET /health` on Test and on Save. URL is validated (`http://` or `https://`, no trailing slash, trimmed).
- States: `Idle`, `Testing`, `Ok(health)`, `Failed(UiError)`.
- Saving the URL persists via `SettingsStore` and rebuilds nothing: `ApiClient` reads `baseUrl` from a `StateFlow` on every call.
- Demo badge: global `AppStatus.health` flow; when `demo_mode == true`, `DemoBadge` is shown in every top bar (phone)
  or at the bottom of the rail (web) and tapping it opens a tooltip/dialog "Demo mode: the backend uses a fake model.
  Set GEMINI_API_KEY on the server for real extraction."
  As built, every place uses `DemoBadgeWithInfo(visible)` from `ui/components/DemoBadge.kt` (badge + info dialog).

### 3.8 Export to Excel (Dashboard + Invoices list) — contract `GET /invoices/export.xlsx` (1.1.0)

The server builds the workbook (sheets "Invoices" + "Line items", backend-design §8.6); the app only downloads and saves it.

Flow (shared by both screens; logic in FE-1's `domain/ExportInvoices.kt`, buttons in FE-2's screens):
1. User taps Export → VM sets `exporting = true` (button shows an 18 dp `CircularProgressIndicator`, disabled).
2. `ExportInvoices(status)`:
   - `repository.exportXlsx(status)` → `GET $base/invoices/export.xlsx[?status=…]` with Ktor (30 s timeout), returns
     `ExportFile(fileName, bytes, invoiceCount)`; `fileName` parsed from `Content-Disposition` (fallback
     `invoices.xlsx`), `invoiceCount` from `X-Invoice-Count` (fallback `-1` = unknown). Non-2xx → `UiError` (same
     mapping as 2.3; a bad status is impossible from the UI but maps to `validation_error`).
   - `saveExportFile(file)` (expect/actual, 6.5):
     - **web (wasmJs):** `FileKit.download(bytes, fileName)` (filekit-core web API, verified in 0.17.1 sources) → the
       browser downloads `invoices-YYYYMMDD.xlsx`; returns `Saved`. Fallback if that fails: `Unsupported`.
     - **Android:** `FileKit.openFileSaver(suggestedName = fileName.removeSuffix(".xlsx"), defaultExtension = "xlsx",
       allowedExtensions = setOf("xlsx"))` (filekit-dialogs, SAF "Create document" dialog) → `null` = `Cancelled`,
       else `file.write(bytes)` → `Saved`. Fallback if the saver throws/unavailable: `Unsupported`.
   - `Unsupported` → outcome `OpenUrl(repository.exportXlsxUrl(status))`: the screen opens the URL with
     `LocalUriHandler.current.openUri(url)` (web: new tab, the `Content-Disposition: attachment` header makes it a
     download; Android: system browser downloads it).
3. Snackbar: `Saved` → "Exported N invoices" ("Exported 1 invoice"; if count unknown "Exported invoices.xlsx");
   `Cancelled` → nothing; `OpenUrl` → "Opening the download in your browser…"; `Err` → "Couldn't export: {error.title}".
4. `exporting = false`. No navigation, no state change in the list.

UiState additions (FE-2): `HomeUiState.exporting: Boolean`, `InvoicesUiState.exporting: Boolean`; one-off
`UiEvent.Snackbar(text)` / `UiEvent.OpenUrl(url)` on the existing event channel.

---

## 4. KMP project structure

```
app/
  settings.gradle.kts            include(":composeApp", ":androidApp")
  build.gradle.kts               plugins { ... apply false }
  gradle.properties
  gradle/libs.versions.toml
  gradle/wrapper/ (gradle-wrapper.jar, gradle-wrapper.properties → 9.8.1)
  gradlew, gradlew.bat
  androidApp/
    build.gradle.kts             com.android.application + compose plugins
    src/main/AndroidManifest.xml INTERNET, cleartext via network_security_config
    src/main/res/xml/network_security_config.xml   cleartext only for 10.0.2.2, localhost, 127.0.0.1 (release)
    src/debug/res/xml/network_security_config.xml  debug override: cleartext everywhere (LAN IP on a phone)
    src/main/res/mipmap-anydpi-v26/ic_launcher.xml + drawable/ic_launcher_foreground.xml (indigo "₹ scan" glyph)
    src/main/res/values/strings.xml, themes.xml (Theme.Material.Light.NoActionBar, splash = #4F46E5)
    src/main/kotlin/com/invoiceai/android/MainActivity.kt   enableEdgeToEdge(); FileKit.init(this); setContent { App(AppContainer(...)) }
  composeApp/
    build.gradle.kts             kotlin multiplatform + com.android.kotlin.multiplatform.library + compose
    src/commonMain/composeResources/font/*.ttf
    src/commonMain/kotlin/com/invoiceai/
      App.kt                     @Composable fun App(container: AppContainer)   (theme + AppScaffold + NavHost)
      di/AppContainer.kt, di/AppStatus.kt
      platform/Platform.kt       expect declarations (see 6.5): defaultBaseUrl, startupBaseUrlOverride, isWeb
      platform/ExportSaver.kt    expect suspend fun saveExportFile(file: ExportFile): SaveResult (3.8, 6.5)
      data/model/Dtos.kt         @Serializable DTOs (6.3)
      data/api/ApiClient.kt      Ktor HttpClient factory + Json
      data/api/InvoiceApi.kt     one suspend fun per operation
      data/api/ApiError.kt       ApiException, error-envelope parsing
      data/settings/SettingsStore.kt   expect class
      data/InvoiceRepositoryImpl.kt
      domain/InvoiceRepository.kt      interface (frozen, 6.2)
      domain/PickedFile.kt, UiError.kt, Result.kt, Validation.kt (client hints), PatchBuilder.kt,
      domain/ExportInvoices.kt    export use case (3.8): ExportFile, SaveResult, ExportOutcome
      domain/format/Money.kt, Dates.kt, FieldNames.kt
      navigation/Routes.kt, AppNavHost.kt, AppScaffold.kt, TopLevelDestination.kt,
      navigation/BrowserNavigation.kt   expect BindBrowserNavigation (6.5)
      ui/theme/Color.kt, ExtendedColors.kt, Type.kt, Shape.kt, Spacing.kt, Theme.kt, AppIcons.kt
      ui/components/…            (ownership in section 8)
      ui/screens/home/…, invoices/…, review/…, settings/…, upload/…, detail/…
      ui/preview/SampleData.kt
    src/androidMain/kotlin/com/invoiceai/platform/…  actuals (PlatformAndroid.kt, ExportSaverAndroid.kt, FilePlatformAndroid.kt)
    src/androidMain/kotlin/com/invoiceai/navigation/BrowserNavigation.android.kt   no-op actual
    src/wasmJsMain/kotlin/com/invoiceai/main.kt       ComposeViewport(document.body!!) { App(AppContainer(...)) }
    src/wasmJsMain/kotlin/com/invoiceai/platform/…   actuals (PlatformWasm.kt, ExportSaverWasm.kt, FilePlatformWasm.kt + DropZone JS interop)
    src/wasmJsMain/kotlin/com/invoiceai/navigation/BrowserNavigation.wasmJs.kt     bindToBrowserNavigation actual
    src/wasmJsMain/resources/index.html, styles.css   (contents below)
    src/commonTest/kotlin/…      Money, PatchBuilder, Validation, DTO round-trip vs contract/examples
```

`composeApp/src/wasmJsMain/resources/index.html` (FE-1) — full-viewport canvas host; the script tag loads the
webpack bundle named in 5.2 (`outputFileName = "composeApp.js"`); it sits at the end of `<body>` so
`document.body` exists when `main()` calls `ComposeViewport(document.body!!)`:

```html
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>InvoiceAI</title>
  <link type="text/css" rel="stylesheet" href="styles.css">
</head>
<body>
  <script type="application/javascript" src="composeApp.js"></script>
</body>
</html>
```

`styles.css`: `html, body { width: 100%; height: 100%; margin: 0; padding: 0; overflow: hidden; background: #F7F8FA; }`
(full viewport, no scrollbars; Compose draws everything; background = light `background` token to avoid a white flash).

**kotlinx-browser fallback (FE-1):** `kotlinx.browser.window` / `document` / `localStorage` are used by the wasm actuals.
In recent Kotlin versions these live in the separate library `org.jetbrains.kotlinx:kotlinx-browser` (latest **0.6.1**,
Maven Central, checked 2026-12-22) instead of the wasm stdlib. If they do not resolve (or are deprecated-as-error) in
`wasmJsMain`, add catalog entry `kotlinx-browser = { module = "org.jetbrains.kotlinx:kotlinx-browser", version = "0.6.1" }`
and `wasmJsMain.dependencies { implementation(libs.kotlinx.browser) }`. Do not add it pre-emptively if the build is green.

Package root `com.invoiceai`. Android: `applicationId = "com.invoiceai.app"`, androidApp namespace `com.invoiceai.android`,
composeApp library namespace `com.invoiceai.shared`. Compose resources package: `invoiceai.composeapp.generated.resources`
(set `compose.resources { packageOfResClass = "com.invoiceai.resources"; publicResClass = false }`).

### 4.1 Architecture

```mermaid
flowchart TB
  subgraph UI["ui (commonMain)"]
    S[Screen composable] -->|collectAsStateWithLifecycle| VM[ViewModel]
    S -->|onEvent calls| VM
  end
  VM -->|suspend calls| R[domain.InvoiceRepository]
  R -.impl.-> RI[data.InvoiceRepositoryImpl]
  RI --> API[data.api.InvoiceApi - Ktor]
  RI --> SS[data.settings.SettingsStore]
  API --> BE[(FastAPI backend)]
  subgraph Platform["expect/actual"]
    SS
    PF[file picking / camera / drop]
    BU[defaultBaseUrl]
  end
  S --> PF
```

- **MVVM, unidirectional.** Each screen: `XScreen(container, nav callbacks)` creates its VM with
  `viewModel { XViewModel(container.repository, …) }` (lifecycle-viewmodel-compose, works on wasm), collects
  `uiState` with `collectAsStateWithLifecycle()`, and passes state + lambdas to a stateless `XContent(state, onX…)`.
  `XContent` is what `@Preview` and two-pane reuse.
- UiState is an immutable `data class` (or sealed interface for mutually exclusive phases), exposed as
  `StateFlow` via `MutableStateFlow.asStateFlow()`; updates with `_state.update { }`. One-off events (snackbars,
  navigation after upload) via a `Channel<UiEvent>(BUFFERED).receiveAsFlow()` collected in `LaunchedEffect`.
- Repository returns `Outcome<T>` (`sealed interface Outcome<out T> { data class Ok<T>(val value: T); data class Err(val error: UiError) }`),
  never throws to the UI.

### 4.2 DI decision: manual `AppContainer` (not Koin)

Justification: ~6 ViewModels and 3 singletons; Koin adds a dependency whose KMP/Wasm artifacts must match
Kotlin 2.5 (its latest stable 4.2.2 vs Koin 4.3 still beta at check time), more setup per platform, and
runtime-resolution errors. A plain class is compile-time safe, works identically on Android and wasm, and is
trivial for three parallel builders to share.

```kotlin
class AppContainer(val settingsStore: SettingsStore) {
    val baseUrl: StateFlow<String>                  // initial = settingsStore.getString(KEY_BASE_URL) ?: defaultBaseUrl()
    fun setBaseUrl(url: String)                     // persists + updates flow
    val themeMode: StateFlow<ThemeMode>; fun setThemeMode(m: ThemeMode)
    val httpClient: HttpClient                      // = createHttpClient(), created once; also used by Coil
    val api: InvoiceApi                             // = InvoiceApi(httpClient, baseUrl)
    val repository: InvoiceRepository               // = InvoiceRepositoryImpl(api)
    val appStatus: AppStatus                        // health flow + needsReviewCount flow; refresh()  (di/AppStatus.kt)
    val exportInvoices: ExportInvoices              // = ExportInvoices(repository)  (Export to Excel, 3.8)
    val appScope: CoroutineScope                    // SupervisorJob() + Dispatchers.Main
}
```

Android: `AppContainer(SettingsStore(applicationContext))` held in `MainActivity` companion/lazy (survives
recreation via `remember` not needed; create once in a `by lazy` on an `Application`-less singleton object `AndroidContainer`).
Web: `AppContainer(SettingsStore())` in `main()`.

### 4.3 Navigation

`org.jetbrains.androidx.navigation:navigation-compose` (type-safe `@Serializable` routes, 2.10.0). NavHost in
`AppNavHost`. Top-level navigation uses `navigate(route) { popUpTo(graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }`.
Web: the wasm actual of expect `BindBrowserNavigation(navController)` is
`LaunchedEffect(navController) { navController.bindToBrowserNavigation() }` (suspend extension,
`@OptIn(ExperimentalBrowserHistoryApi::class)`) so back/forward and URL fragments work; if the API does not resolve in
this version, make the actual a no-op (do not block the build).

---

## 5. Gradle setup (versions checked 2026-12-22 on Maven Central / Google Maven / kotlinlang.org)

Compatibility basis: KGP 2.5.0 supports Gradle 8.14–9.8.1 and AGP 8.8.2–9.4.1 (kotlinlang "Configure a Gradle project"
table). AGP 9.4 needs Gradle ≥ 9.6.0, JDK ≥ 17, max API 37. Compose MP 1.13.0 maps to Jetpack Compose 1.13.0 and supports
"latest Kotlin". JDK = Android Studio JBR (OpenJDK 25) runs Gradle 9.8; bytecode target 17. AGP 9.5.x and
Kotlin 2.4.21 exist but 9.5 is outside KGP 2.5.0's tested AGP range, so we pin **AGP 9.4.1**.

### 5.1 `gradle/libs.versions.toml`

```toml
[versions]
kotlin = "2.5.0"
agp = "9.4.1"
compose-multiplatform = "1.13.0"
compose-material3 = "1.13.0"            # versioned separately from CMP; 1.13.0 stable verified on Maven Central 2026-12-22 (org/jetbrains/compose/material3/material3/1.13.0). If CMP is bumped, use the material3 version its release notes name.
androidx-activity = "1.13.1"
androidx-lifecycle = "2.11.0"          # org.jetbrains.androidx.lifecycle (KMP)
androidx-navigation = "2.10.0"         # org.jetbrains.androidx.navigation (KMP)
ktor = "3.6.3"
kotlinx-coroutines = "1.11.0"
kotlinx-serialization = "1.13.0"
coil = "3.7.0"
filekit = "0.17.1"
android-compileSdk = "36"   # as built: "37" + android-compileSdkMinor = "1" (navigation 2.10.0 / coil 3.7.0 AARs need 37.1+)
android-targetSdk = "36"
android-minSdk = "24"

[libraries]
compose-runtime = { module = "org.jetbrains.compose.runtime:runtime", version.ref = "compose-multiplatform" }
compose-foundation = { module = "org.jetbrains.compose.foundation:foundation", version.ref = "compose-multiplatform" }
compose-ui = { module = "org.jetbrains.compose.ui:ui", version.ref = "compose-multiplatform" }
compose-components-resources = { module = "org.jetbrains.compose.components:components-resources", version.ref = "compose-multiplatform" }
compose-ui-tooling-preview = { module = "org.jetbrains.compose.ui:ui-tooling-preview", version.ref = "compose-multiplatform" }
compose-ui-tooling = { module = "org.jetbrains.compose.ui:ui-tooling", version.ref = "compose-multiplatform" }
compose-material3 = { module = "org.jetbrains.compose.material3:material3", version.ref = "compose-material3" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "androidx-activity" }
androidx-lifecycle-viewmodel-compose = { module = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "androidx-lifecycle" }
androidx-lifecycle-runtime-compose = { module = "org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose", version.ref = "androidx-lifecycle" }
androidx-navigation-compose = { module = "org.jetbrains.androidx.navigation:navigation-compose", version.ref = "androidx-navigation" }
ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-content-negotiation = { module = "io.ktor:ktor-client-content-negotiation", version.ref = "ktor" }
ktor-serialization-kotlinx-json = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }
ktor-client-logging = { module = "io.ktor:ktor-client-logging", version.ref = "ktor" }
ktor-client-okhttp = { module = "io.ktor:ktor-client-okhttp", version.ref = "ktor" }
ktor-client-js = { module = "io.ktor:ktor-client-js", version.ref = "ktor" }
ktor-client-mock = { module = "io.ktor:ktor-client-mock", version.ref = "ktor" }
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "kotlinx-coroutines" }
kotlinx-coroutines-android = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "kotlinx-coroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "kotlinx-coroutines" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "kotlinx-serialization" }
coil-compose = { module = "io.coil-kt.coil3:coil-compose", version.ref = "coil" }
coil-network-ktor3 = { module = "io.coil-kt.coil3:coil-network-ktor3", version.ref = "coil" }
filekit-core = { module = "io.github.vinceglb:filekit-core", version.ref = "filekit" }
filekit-dialogs-compose = { module = "io.github.vinceglb:filekit-dialogs-compose", version.ref = "filekit" }
kotlin-test = { module = "org.jetbrains.kotlin:kotlin-test", version.ref = "kotlin" }

[plugins]
kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
kotlinSerialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
composeCompiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "compose-multiplatform" }
androidApplication = { id = "com.android.application", version.ref = "agp" }
androidMultiplatformLibrary = { id = "com.android.kotlin.multiplatform.library", version.ref = "agp" }
```

Do not use the deprecated `compose.material3` / `compose.runtime` plugin accessors; use the catalog coordinates above.

### 5.2 `composeApp/build.gradle.kts` (shape)

```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {                              // AGP 9 KMP library DSL; if unresolved in 9.4.1, use `androidLibrary { }` (older name)
        namespace = "com.invoiceai.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
        androidResources { enable = true } // required for Compose resources (fonts)
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("composeApp")
        browser {
            commonWebpackConfig { outputFileName = "composeApp.js"; devServer = (devServer ?: org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig.DevServer()).apply { port = 8080 } }
        }
        binaries.executable()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime); implementation(libs.compose.foundation); implementation(libs.compose.ui)
            implementation(libs.compose.material3); implementation(libs.compose.components.resources)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.androidx.lifecycle.viewmodel.compose); implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.androidx.navigation.compose)
            implementation(libs.ktor.client.core); implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json); implementation(libs.ktor.client.logging)
            implementation(libs.kotlinx.coroutines.core); implementation(libs.kotlinx.serialization.json)
            implementation(libs.coil.compose); implementation(libs.coil.network.ktor3)
            implementation(libs.filekit.core); implementation(libs.filekit.dialogs.compose)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp); implementation(libs.kotlinx.coroutines.android)
            implementation(libs.androidx.activity.compose)
        }
        wasmJsMain.dependencies { implementation(libs.ktor.client.js) }
        commonTest.dependencies {
            implementation(libs.kotlin.test); implementation(libs.kotlinx.coroutines.test); implementation(libs.ktor.client.mock)
        }
    }
}
compose.resources { packageOfResClass = "com.invoiceai.resources"; publicResClass = false }
```

Web dev server port **8080** (matches backend default `CORS_ORIGINS`).

### 5.3 `androidApp/build.gradle.kts`

```kotlin
plugins {
    alias(libs.plugins.androidApplication)       // Kotlin is built into AGP 9: no kotlin-android plugin
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}
android {
    namespace = "com.invoiceai.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    // As built: compileSdk { version = release(37) { minorApiLevel = 1 } } (compileSdk "37" + compileSdkMinor "1"
    // in libs.versions.toml); composeApp's androidLibrary block uses compileSdk = 37. targetSdk stays 36, minSdk 24.
    defaultConfig {
        applicationId = "com.invoiceai.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1; versionName = "1.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
}
// src/debug/res/xml/network_security_config.xml overrides src/main's in debug builds (see 6.5)
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(projects.composeApp)
    implementation(libs.androidx.activity.compose)
    implementation(libs.filekit.dialogs.compose)   // for FileKit.init(this) in MainActivity
    debugImplementation(libs.compose.ui.tooling)
}
```

### 5.4 Root files

- `settings.gradle.kts`: `pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }`,
  `dependencyResolutionManagement { repositories { google(); mavenCentral() } }`, `rootProject.name = "invoice-ai-app"`,
  `enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")`, `include(":composeApp", ":androidApp")`.
- `build.gradle.kts`: all plugins from the catalog with `apply false`.
- `gradle.properties`: `org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8`, `org.gradle.configuration-cache=true`,
  `org.gradle.caching=true`, `kotlin.code.style=official`, `android.useAndroidX=true`, `android.nonTransitiveRClass=true`.
- `local.properties` (git-ignored, created by builder): `sdk.dir=C\:\\Users\\<user>\\AppData\\Local\\Android\\Sdk`.
- Gradle wrapper **9.8.1**: generate with any Gradle on PATH is not available, so the builder writes
  `gradle/wrapper/gradle-wrapper.properties` with `distributionUrl=https\://services.gradle.org/distributions/gradle-9.8.1-bin.zip`
  and obtains `gradle-wrapper.jar` + `gradlew`/`gradlew.bat` by downloading the 9.8.1 distribution zip into the
  scratchpad, running its `bin/gradle.bat wrapper --gradle-version 9.8.1` once inside `app/`. Commit wrapper files.

### 5.5 Build / run commands (PowerShell or Git Bash, from `app/`)

```
# once per shell (Git Bash)
export JAVA_HOME="$LOCALAPPDATA/Programs/Android Studio/jbr"
# PowerShell: $env:JAVA_HOME = "$env:LOCALAPPDATA\Programs\Android Studio\jbr"

./gradlew :androidApp:assembleDebug                 # → androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :androidApp:installDebug                  # with emulator running
./gradlew :composeApp:wasmJsBrowserDevelopmentRun   # dev server http://localhost:8080
./gradlew :composeApp:wasmJsBrowserDistribution     # → composeApp/build/dist/wasmJs/productionExecutable/
./gradlew :composeApp:allTests                      # commonTest on android host + wasm (wasm needs a browser; use :composeApp:testAndroidHostTest if headless fails)
```

Note: Gradle running on JDK 25 is fine; if any plugin complains, set `org.gradle.java.home` to the JBR in `gradle.properties` only locally (never commit an absolute path).

---

## 6. Contracts between frontend modules (frozen — builders code against these from minute 0)

### 6.1 Theme API (FE-1)

```kotlin
@Composable fun InvoiceTheme(themeMode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit)
enum class ThemeMode { System, Light, Dark }
@Immutable data class StatusColors(val fg: Color, val bg: Color)
@Immutable data class ExtendedColors(
    val autoApproved: StatusColors, val needsReview: StatusColors, val approved: StatusColors, val demo: StatusColors,
    val issueBorder: Color, val issueFill: Color,
    val confHigh: Color, val confMid: Color, val confLow: Color, val track: Color,
)
val LocalExtendedColors: ProvidableCompositionLocal<ExtendedColors>
object AppTheme { val extended: ExtendedColors @Composable get() }   // AppTheme.extended.needsReview.fg
object Space { val xxs = 2.dp; val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 24.dp; val xxl = 32.dp; val xxxl = 48.dp }
object AppTypeScale { val mono: TextStyle @Composable get(); val money: TextStyle @Composable get() /* titleMedium + tnum */ }
object AppIcons { val Home: ImageVector; val List; val Inbox; val Settings; val Upload; val Camera; val Description; val CheckCircle;
                  val Warning; val Error; val AutoAwesome; val ArrowBack; val Edit; val Refresh; val Add; val Close; val Delete; val Download }
fun InvoiceStatus.colors(ext: ExtendedColors): StatusColors; fun InvoiceStatus.label(): String; fun InvoiceStatus.icon(): ImageVector
```

### 6.2 Domain / repository (FE-1)

```kotlin
interface InvoiceRepository {
    suspend fun health(): Outcome<Health>
    suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit = {}): Outcome<Invoice>
    suspend fun list(status: InvoiceStatus? = null, limit: Int = 50, offset: Int = 0): Outcome<List<Invoice>>
    suspend fun get(id: String): Outcome<Invoice>
    suspend fun patch(id: String, patch: JsonObject /* {"fields":{...}} from PatchBuilder */): Outcome<Invoice>
    suspend fun approve(id: String): Outcome<Invoice>
    suspend fun stats(): Outcome<Stats>
    fun fileUrl(id: String): String        // "${baseUrl}/invoices/$id/file"
    suspend fun exportXlsx(status: InvoiceStatus? = null): Outcome<ExportFile>   // GET /invoices/export.xlsx (3.8)
    fun exportXlsxUrl(status: InvoiceStatus? = null): String  // "${baseUrl}/invoices/export.xlsx" + ("?status=${status.wire}" if non-null)
}
data class ExportFile(val fileName: String, val bytes: ByteArray, val invoiceCount: Int /* -1 = header missing */)
sealed interface SaveResult { data object Saved : SaveResult; data object Cancelled : SaveResult
    data object Unsupported : SaveResult; data class Failed(val error: UiError) : SaveResult }
sealed interface ExportOutcome { data class Saved(val count: Int, val fileName: String) : ExportOutcome
    data object Cancelled : ExportOutcome; data class OpenUrl(val url: String) : ExportOutcome
    data class Err(val error: UiError) : ExportOutcome }
class ExportInvoices(private val repository: InvoiceRepository,
                     private val save: suspend (ExportFile) -> SaveResult = ::saveExportFile) {
    suspend operator fun invoke(status: InvoiceStatus?): ExportOutcome }   // flow in 3.8; container exposes `exportInvoices`
data class PickedFile(val name: String, val bytes: ByteArray, val mimeType: String)  // best guess: mimeForFileName(name) ?: "application/octet-stream"; thumbnail only
sealed interface Outcome<out T> { data class Ok<T>(val value: T) : Outcome<T>; data class Err(val error: UiError) : Outcome<Nothing> }
data class UiError(val kind: Kind, val code: String?, val title: String, val message: String, val httpStatus: Int?) {
    enum class Kind { Network, Client, Server } }
object PatchBuilder { fun build(original: InvoiceFields, edited: InvoiceFields): JsonObject? /* null = no changes */ }
object ClientChecks { fun hints(fields: InvoiceFields): List<Issue> /* mirrors backend rules; codes from contract */ ;
                      fun checkUpload(size: Long): UiError? /* size only; type is checked by the server (415) */ }
fun mimeForFileName(name: String): String?  // png→image/png, jpg/jpeg→image/jpeg, webp→image/webp, pdf→application/pdf, else null
```

`AppStatus` (FE-1, file `di/AppStatus.kt`): `val health: StateFlow<Health?>`, `val needsReviewCount: StateFlow<Int>`, `fun refresh()` (calls
/health + /stats; called on start, after upload/patch/approve, and on Settings save).

### 6.3 DTOs — `data/model/Dtos.kt` (FE-1; mirrors `contract/openapi.yaml` exactly)

```kotlin
@Serializable(with = InvoiceStatusSerializer::class)
enum class InvoiceStatus(val wire: String) {
    AutoApproved("auto_approved"), NeedsReview("needs_review"), Approved("approved"),
    Unknown("unknown");   // any value this client does not know (contract: new enum values are MINOR changes)
    companion object { fun from(w: String) = entries.firstOrNull { it.wire == w && it != Unknown } ?: Unknown }
}
object InvoiceStatusSerializer : KSerializer<InvoiceStatus> {
    override val descriptor = PrimitiveSerialDescriptor("InvoiceStatus", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder) = InvoiceStatus.from(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: InvoiceStatus) = encoder.encodeString(value.wire)
}
// UI: Unknown → label "Unknown", neutral colours (surfaceVariant / onSurfaceVariant), AppIcons.Description;
// never sent as a filter (InvoicesRoute filter chips only offer the three known values).
@Serializable data class Issue(val field: String? = null, val code: String, val message: String)   // code kept as String; see IssueCode
enum class IssueCode(val wire: String) { MissingField("missing_field"), SubtotalMismatch("subtotal_mismatch"),
    TotalMismatch("total_mismatch"), LineAmountMismatch("line_amount_mismatch"), InvalidGstin("invalid_gstin"),
    InvalidDate("invalid_date"), FutureDate("future_date"), InvalidCurrency("invalid_currency"),
    LowConfidence("low_confidence"), ExtractionFailed("extraction_failed"), Unknown("");
    companion object { fun from(w: String) = entries.firstOrNull { it.wire == w } ?: Unknown } }
@Serializable data class LineItem(
    val description: String? = null, val quantity: Double? = null,
    @SerialName("unit_price") val unitPrice: Double? = null, val amount: Double? = null)
@Serializable data class InvoiceFields(
    @SerialName("vendor_name") val vendorName: String? = null,
    @SerialName("vendor_gstin") val vendorGstin: String? = null,
    @SerialName("invoice_number") val invoiceNumber: String? = null,
    @SerialName("invoice_date") val invoiceDate: String? = null,
    val currency: String? = null,
    @SerialName("line_items") val lineItems: List<LineItem> = emptyList(),
    val subtotal: Double? = null, @SerialName("tax_total") val taxTotal: Double? = null, val total: Double? = null)
@Serializable data class Invoice(
    val id: String, val status: InvoiceStatus,
    @SerialName("created_at") val createdAt: String, @SerialName("updated_at") val updatedAt: String,
    @SerialName("approved_at") val approvedAt: String? = null,
    @SerialName("file_name") val fileName: String, @SerialName("mime_type") val mimeType: String,
    val fields: InvoiceFields,
    @SerialName("field_confidence") val fieldConfidence: Map<String, Double> = emptyMap(),
    val issues: List<Issue> = emptyList(), val model: String, @SerialName("latency_ms") val latencyMs: Long)
@Serializable data class StatusCounts(@SerialName("auto_approved") val autoApproved: Int,
    @SerialName("needs_review") val needsReview: Int, val approved: Int)
@Serializable data class CurrencyTotal(val currency: String, val total: Double, @SerialName("invoice_count") val invoiceCount: Int)
@Serializable data class EvalSummary(@SerialName("run_at") val runAt: String, val model: String,
    @SerialName("invoice_count") val invoiceCount: Int, @SerialName("field_accuracy") val fieldAccuracy: Double,
    @SerialName("line_item_f1") val lineItemF1: Double, @SerialName("routing_accuracy") val routingAccuracy: Double)
@Serializable data class Stats(@SerialName("invoice_count") val invoiceCount: Int, @SerialName("by_status") val byStatus: StatusCounts,
    @SerialName("totals_by_currency") val totalsByCurrency: List<CurrencyTotal>,
    @SerialName("avg_latency_ms") val avgLatencyMs: Double? = null, @SerialName("latest_eval") val latestEval: EvalSummary? = null)
@Serializable data class Health(val status: String, val version: String, @SerialName("demo_mode") val demoMode: Boolean, val model: String)
@Serializable data class ErrorBody(val code: String, val message: String, val details: JsonElement? = null)
@Serializable data class ErrorEnvelope(val error: ErrorBody)
```

`Json { ignoreUnknownKeys = true; explicitNulls = true; encodeDefaults = true }` (lenient on read for forward compat; the
contract's `additionalProperties: false` binds the server, not the client). This single app `Json` is used for decoding
**and** for encoding PATCH line items; `explicitNulls = true` is required because the contract `LineItem` requires all four
keys (null allowed) — `explicitNulls = false` would drop `"description": null` and the server would answer 422. Test: decode every file in
`contract/examples/` (copied into `commonTest` as string constants) without error.

### 6.4 API client (FE-1)

- `createHttpClient()` in commonMain uses the platform default engine (`HttpClient { … }` picks OkHttp / Js from the classpath),
  installs `ContentNegotiation(json)`, `install(HttpTimeout) { requestTimeoutMillis = 30_000; if (!isWeb) connectTimeoutMillis = 10_000 }`
  (connect timeout on Android only: the Ktor Js engine supports only the request timeout),
  `Logging(level = INFO)` in debug only, `expectSuccess = false`; `InvoiceApi` checks status and parses `ErrorEnvelope` for non-2xx
  (fallback `UiError(Server, null, "Something went wrong", "HTTP $status")` if body isn't an envelope).
- Upload: `client.submitFormWithBinaryData(url = "$base/invoices", formData = formData { append("file", file.bytes, Headers.build {
  append(HttpHeaders.ContentType, file.mimeType); append(HttpHeaders.ContentDisposition, "filename=\"${file.name}\"") }) }) {
  timeout { requestTimeoutMillis = 120_000 }
  onUpload { sent, total -> if (total != null && total > 0) onProgress(sent.toFloat() / total.toFloat()) } }`
  (Ktor 3 `ProgressListener` is `suspend (bytesSentTotal: Long, contentLength: Long?) -> Unit`; on wasm no progress events
  arrive, UI shows indeterminate progress, see 3.3); expect **201**.
- Patch: `PATCH $base/invoices/{id}` with `contentType(Json)` and the `JsonObject` body. `PatchBuilder` rules: include a key iff
  its value differs (`vendor_name` etc.; trimmed strings, empty → `JsonNull`); `line_items` included whole if list differs;
  money/qty as JSON numbers; returns `null` when nothing changed (Save disabled). Output shape: `{"fields":{...}}`.
  Line items are encoded with the app `Json` (`explicitNulls = true`) so **all four keys are always present** per item
  (`"description": null` included); deleting every line item sends `"line_items": []`, never `null` (the server rejects null).
  commonTest: the encoded patch for a line with null description contains `"description":null`, and an emptied list encodes as `[]`.
- List: `GET $base/invoices` with `parameter("status", status?.wire)`, `limit`, `offset`.
- Export (3.8): `InvoiceApi.exportXlsxUrl(status: InvoiceStatus?): String` builds the absolute URL (same base, `status`
  query only when non-null); `suspend fun InvoiceApi.downloadExport(status: InvoiceStatus?): ExportFile` does
  `client.get(exportXlsxUrl(status))`, expects 200, reads `bodyAsBytes()`, `fileName` from
  `headers[HttpHeaders.ContentDisposition]` (regex `filename="([^"]+)"`, fallback `invoices.xlsx`), `invoiceCount` from
  `headers["X-Invoice-Count"]?.toIntOrNull() ?: -1`; non-2xx → `ErrorEnvelope` → `ApiException` as for every call. On web
  the backend must expose these headers via CORS (contract 1.1.0 does: `Content-Disposition`, `X-Invoice-Count`).
- Coil image loader: `setSingletonImageLoaderFactory { ctx -> ImageLoader.Builder(ctx).components { add(KtorNetworkFetcherFactory(container.httpClient)) }.crossfade(true).build() }` in `App`
  (`container.httpClient` is the shared client from 4.2).

### 6.5 expect/actual points

Package `com.invoiceai.platform` unless the row says otherwise.

| Declaration (commonMain) | Android actual | wasmJs actual | Owner |
|---|---|---|---|
| `expect fun defaultBaseUrl(): String` | `"http://10.0.2.2:8000"` | `"http://${window.location.hostname.ifEmpty { "localhost" }}:8000"` → `http://localhost:8000` in dev | FE-1 |
| `expect fun startupBaseUrlOverride(): String?` | `null` | `URLSearchParams(window.location.search).get("api")` trimmed, trailing `/` removed, only if it starts with `http://` or `https://`; else `null` | FE-1 |
| `expect val isWeb: Boolean` | `false` | `true` | FE-1 |
| `expect class SettingsStore { fun getString(key: String): String?; fun putString(key: String, value: String) }` | `SharedPreferences("invoiceai")`, ctor takes `Context` | `kotlinx.browser.localStorage` (no-arg ctor) | FE-1 |
| `@Composable expect fun rememberCameraLauncher(onResult: (PickedFile?) -> Unit, onError: (UiError) -> Unit): (() -> Unit)?` | FileKit `rememberCameraPickerLauncher` → `PlatformFile.readBytes()`, name `photo_<millis>.jpg`, mime `image/jpeg` | returns `null` (button hidden) | FE-3 |
| `@Composable expect fun Modifier.fileDropTarget(enabled: Boolean, onDragActive: (Boolean) -> Unit, onDropped: (PickedFile) -> Unit): Modifier` | returns `this` (no-op) | registers `dragenter/dragover/dragleave/drop` on `document` in a `DisposableEffect`, `preventDefault()`, takes first `File`, reads with `FileReader.readAsArrayBuffer` → `Int8Array` → `ByteArray` (loop copy), mime from name | FE-3 |
| `@Composable expect fun BindBrowserNavigation(navController: NavHostController)` — package **`com.invoiceai.navigation`**, file `commonMain/.../navigation/BrowserNavigation.kt` | no-op, `androidMain/.../navigation/BrowserNavigation.android.kt` | `LaunchedEffect(navController) { navController.bindToBrowserNavigation() }` or no-op if API missing (see 4.3), `wasmJsMain/.../navigation/BrowserNavigation.wasmJs.kt` | FE-2 |
| `expect suspend fun saveExportFile(file: ExportFile): SaveResult` — file `platform/ExportSaver.kt` | `ExportSaverAndroid.kt`: `FileKit.openFileSaver(suggestedName, defaultExtension = "xlsx", allowedExtensions = setOf("xlsx"))` → `null` ⇒ `Cancelled`; else `file.write(bytes)` ⇒ `Saved`; exception ⇒ `Unsupported` (caller falls back to opening the URL) | `ExportSaverWasm.kt`: `FileKit.download(file.bytes, file.fileName)` ⇒ `Saved`; exception ⇒ `Unsupported` | FE-1 |
| `@Composable expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)` — file `platform/FilePlatform.kt` (added during build) | `androidx.activity.compose.BackHandler(enabled, onBack)` | no-op (browser back is handled by `BindBrowserNavigation`) | FE-3 |

Base URL resolution (in `AppContainer` init, FE-1): `startupBaseUrlOverride()?.also { settingsStore.putString(KEY_BASE_URL, it) }
?: settingsStore.getString(KEY_BASE_URL) ?: defaultBaseUrl()`. So the GitHub Pages build is opened once as
`https://<user>.github.io/invoice-ai/?api=https://<backend>` and remembers it. No build-time config (no generated `BuildConfig`).

File picking itself is **common**: FileKit `rememberFilePickerLauncher(type = FileKitType.File(listOf("png","jpg","jpeg","webp","pdf")))`
→ `PlatformFile` → `name`, `readBytes()` (suspend) → `PickedFile`. Android needs `FileKit.init(this)` in `MainActivity.onCreate`
(no-op/absent API on newer FileKit is fine: if `init` is not found, remove the line).

Android manifest (`androidApp/src/main/AndroidManifest.xml`): `<uses-permission android:name="android.permission.INTERNET"/>` and
`android:networkSecurityConfig="@xml/network_security_config"` only — **no** `android:usesCleartextTraffic` (it is ignored on
API 24+ when a network security config is set). Two resource files with the same name:

```xml
<!-- androidApp/src/main/res/xml/network_security_config.xml  (release + base) -->
<network-security-config>
  <base-config cleartextTrafficPermitted="false"/>
  <domain-config cleartextTrafficPermitted="true">
    <domain includeSubdomains="false">10.0.2.2</domain>
    <domain includeSubdomains="false">localhost</domain>
    <domain includeSubdomains="false">127.0.0.1</domain>
  </domain-config>
</network-security-config>

<!-- androidApp/src/debug/res/xml/network_security_config.xml  (debug override) -->
<network-security-config>
  <base-config cleartextTrafficPermitted="true"/>
</network-security-config>
```

The debug override lets a LAN IP like `http://192.168.1.5:8000` typed in Settings work on a real phone; release builds need
HTTPS except for the emulator/loopback hosts. `com.android.application` has a `debug` build type, so `src/debug` exists
(the KMP library module has no build types; that is why this lives in `androidApp`). No CAMERA permission declared
(FileKit then needs none).

### 6.6 Formatting helpers (FE-1, `domain/format`, pure common Kotlin — no `String.format` on wasm)

```kotlin
fun formatMoney(value: Double?, currency: String?): String   // null → "—"; INR → "₹1,84,250.50"; USD → "$1,200.00"; EUR "€"; GBP "£"; else "AED 1,200.00"
fun formatAmountPlain(value: Double?): String                // "1,200.00" (Indian grouping when currency INR or null)
fun formatQuantity(q: Double?): String                       // 3 → "3", 2.5 → "2.5", up to 3 dp, trims zeros
fun formatPercent(v: Double): String                         // 0.934 → "93%"
fun formatInvoiceDate(iso: String?): String                  // "2026-12-01" → "01 Dec 2026"; unparseable → raw string; null → "—"
fun formatTimestamp(iso: String): String                     // "2026-12-22T09:41:03Z" → "22 Dec 2026, 09:41 UTC" (substring parse)
fun formatLatency(ms: Double?): String                       // 57 → "57 ms", 2840.5 → "2.8 s", null → "—"
```

Money algorithm: `paise = round(abs(v) * 100).toLong()`; `rupees = paise / 100`; `p = paise % 100` padded to 2;
Indian grouping: last 3 digits, then groups of 2 from the right (`12345678` → `1,23,45,678`); Western grouping (groups of 3)
for non-INR; prefix `-` when negative. Unit tests: `184250.5 → ₹1,84,250.50`, `1180.0 → ₹1,180.00`, `0.005 → ₹0.01`, `-50 → -₹50.00`, `1200 USD → $1,200.00`.

Field labels (`FieldNames.kt`): vendor_name "Vendor name", vendor_gstin "GSTIN", invoice_number "Invoice no.",
invoice_date "Invoice date", currency "Currency", line_items "Line items", subtotal "Subtotal", tax_total "Tax (GST)", total "Total".
Build note: the tax label depends on currency (`taxLabel(currency)` / `fieldLabel(key, currency)`): "Tax (GST)" for INR or
no currency (also AUD, NZD, SGD, CAD, MYR), "Tax (VAT)" for GBP, EUR and other VAT currencies (AED, SAR, CHF, SEK, NOK,
DKK, PLN, ZAR), plain "Tax" otherwise (e.g. USD).

---

## 7. Component catalogue (who builds what)

| Component (file in `ui/components/`) | Signature (abridged) | Owner |
|---|---|---|
| `StatusChip.kt` | `StatusChip(status: InvoiceStatus, modifier)` | FE-2 |
| `DemoBadge.kt` | `DemoBadge(visible: Boolean, onClick)` | FE-2 |
| `MoneyText.kt` | `MoneyText(value: Double?, currency: String?, style = AppTypeScale.money)` | FE-2 |
| `InvoiceListItem.kt` | `InvoiceListItem(invoice: Invoice, selected: Boolean, onClick)` | FE-2 |
| `KpiCards.kt` | `KpiHeroCard(stats)`, `StatusCountCard(status, count, onClick)`, `EvalCard(eval: EvalSummary?, avgLatencyMs)`, `MetricBar(label, value)` | FE-2 |
| `StateViews.kt` | `EmptyState(...)`, `ErrorState(error, onRetry, onOpenSettings?)`, `SkeletonBox(modifier)`, `ListSkeleton(rows)` | FE-2 |
| `ListDetailLayout.kt` | `ListDetailLayout(list, detail, listWidth = 400.dp)` | FE-2 |
| `ExportExcelButton.kt` | `ExportExcelButton(exporting: Boolean, enabled: Boolean, onClick, compact: Boolean = false, modifier)` — outlined, `AppIcons.Download` + "Export to Excel" (compact: 36 dp tall, still 48 dp touch target) | FE-2 |
| `ConfidenceBar.kt` | `ConfidenceBar(value: Double?, modifier)` | FE-3 |
| `FieldRow.kt` | `FieldRow(label, value: String, confidence: Double?, issues: List<Issue>, mono = false)` | FE-3 |
| `IssueSummaryCard.kt` | `IssueSummaryCard(issues, onIssueClick: (Issue) -> Unit)` | FE-3 |
| `LineItemsTable.kt` | `LineItemsTable(items, currency, issues, confidence)` | FE-3 |
| `TotalsBlock.kt` | `TotalsBlock(fields, issues)` | FE-3 |
| `OriginalFileCard.kt` | `OriginalFileCard(url, mimeType, fileName, expandedLayout: Boolean)` + `ImageViewerDialog` | FE-3 |
| `DropZone.kt` | `DropZone(dragActive, onBrowse, modifier)` | FE-3 |
| `PipelineStepper.kt` | `PipelineStepper(phase: UploadPhase)` | FE-3 |
| `MoneyField.kt` | `MoneyField(label, value: String, onChange, error: String?, suggestion: Double?, onUseSuggestion)` | FE-3 |

---

## 8. Work split: 3 parallel frontend builders (disjoint file ownership)

```mermaid
flowchart LR
  FE1["FE-1 Scaffold + theme + network\n(gradle, androidApp, theme, data, domain, di, wasm main)"]
  FE2["FE-2 Shell + list screens\n(navigation, App scaffold, Home, Invoices, Review, Settings)"]
  FE3["FE-3 Upload + detail + platform\n(Upload/Processing, Detail/Edit/Approve, camera, drop)"]
  FE1 -- "Theme API 6.1, Repository 6.2, DTOs 6.3" --> FE2
  FE1 -- same --> FE3
  FE2 -- "calls UploadScreen / InvoiceDetailScreen / InvoiceDetailContent" --> FE3
```

### FE-1 — Scaffold, theme, network (start immediately; first push within ~30 min: Gradle + DTOs + theme + repository interface)
Owns: `app/settings.gradle.kts`, `app/build.gradle.kts`, `app/gradle.properties`, `app/gradle/**`, `app/gradlew*`, `app/.gitignore`,
`app/androidApp/**`, `app/composeApp/build.gradle.kts`, `composeApp/src/commonMain/composeResources/**`,
`commonMain/.../App.kt`, `di/**` (incl. `di/AppContainer.kt`, `di/AppStatus.kt`), `platform/Platform.kt` (only `defaultBaseUrl`,
`startupBaseUrlOverride`, `isWeb`), `platform/ExportSaver.kt` + actuals `androidMain/.../platform/ExportSaverAndroid.kt` and
`wasmJsMain/.../platform/ExportSaverWasm.kt`, `data/**` (incl. `InvoiceApi.exportXlsxUrl()` / `downloadExport()` and the repository
`exportXlsx` / `exportXlsxUrl`), `domain/**` (incl. `domain/ExportInvoices.kt`),
`ui/theme/**`, `ui/preview/SampleData.kt`, `androidMain/.../platform/PlatformAndroid.kt`, `androidMain/.../data/settings/**`,
`wasmJsMain/.../main.kt`, `wasmJsMain/.../platform/PlatformWasm.kt`, `wasmJsMain/.../data/settings/**`, `wasmJsMain/resources/**`,
`commonTest/**` for its own code.
Deliverable checks: `:androidApp:assembleDebug` and `:composeApp:wasmJsBrowserDistribution` succeed with `App()` showing a
placeholder; DTO tests decode `contract/examples/*.json`; money formatter tests pass.
`App.kt` content: `InvoiceTheme(themeMode) { AppNavHost(container) }` + Coil loader setup. `AppNavHost` is FE-2's; until it exists FE-1 may
call it — the integration agent resolves ordering. (FE-2 must create `navigation/AppNavHost.kt` with the frozen signature
`@Composable fun AppNavHost(container: AppContainer)` as its first file.)

### FE-2 — App shell + list screens
Owns: `navigation/**` (Routes, AppNavHost, AppScaffold, TopLevelDestination, `navigation/BrowserNavigation.kt` with the
`BindBrowserNavigation` expect + both actuals `androidMain/.../navigation/BrowserNavigation.android.kt` and
`wasmJsMain/.../navigation/BrowserNavigation.wasmJs.kt`), `ui/screens/home/**`, `ui/screens/invoices/**`,
`ui/screens/review/**`, `ui/screens/settings/**`, components marked FE-2 in section 7 (incl. `ExportExcelButton.kt`).
Export to Excel (3.8): the Dashboard and Invoices-list buttons, `exporting` UiState, snackbar / `OpenUrl` handling in those
screens; calls FE-1's `container.exportInvoices(status)` only (no Ktor or FileKit code in FE-2 files).
Calls FE-3 entry points with these frozen signatures:
```kotlin
@Composable fun UploadScreen(container: AppContainer, onUploaded: (invoiceId: String) -> Unit, onBack: () -> Unit)
@Composable fun InvoiceDetailScreen(id: String, container: AppContainer, onBack: () -> Unit)          // phone route
@Composable fun InvoiceDetailPane(id: String, container: AppContainer, onChanged: () -> Unit)         // two-pane detail, no back arrow
```
`onChanged` lets list/review VMs refresh after a patch/approve.

### FE-3 — Upload, detail/edit/approve, platform pickers
Owns: `ui/screens/upload/**`, `ui/screens/detail/**` (Screen, Pane, `InvoiceDetailContent`, `EditInvoiceContent`, ViewModel, UiState),
components marked FE-3 in section 7, `platform/FilePlatform.kt` (expect `rememberCameraLauncher`, `fileDropTarget`) and both actuals
`androidMain/.../platform/FilePlatformAndroid.kt`, `wasmJsMain/.../platform/FilePlatformWasm.kt`. Creates the three entry composables
above as its first commit (stubs OK) so FE-2 compiles.

Rules for all three: never edit another builder's file — request changes through the communicator; add only catalog entries
via FE-1; keep every composable previewable (`XContent` + `SampleData`); no hard-coded colours outside `ui/theme`.

### Done = (checked by integration agents)
1. `./gradlew :androidApp:assembleDebug` and `:composeApp:wasmJsBrowserDistribution` succeed from a clean checkout with JBR.
2. With backend in demo mode: web at `localhost:8080` and Android emulator (`10.0.2.2:8000`) can upload, see a needs_review invoice
   with red fields, edit total, save (issues cleared), approve; dashboard counts change.
3. DTO round-trip tests pass against every `contract/examples/*.json`.
4. Export to Excel: on web the Invoices list with filter "Needs review" downloads `invoices-YYYYMMDD.xlsx` and shows
   "Exported N invoices" (N = rows in that filter); on Android the save dialog appears and the snackbar shows the count.
   commonTest (FE-1): `exportXlsxUrl(null)` / `exportXlsxUrl(NeedsReview)` strings; `downloadExport` with Ktor `MockEngine`
   parses filename + count headers and maps a 422 envelope to `UiError`.

---

Sources checked 2026-12-22: Maven Central metadata (Kotlin 2.5.0, Compose MP 1.13.0, material3 1.13.0 (re-verified: stable artifact present, latest pre-release 1.14.0-alpha01), Ktor 3.6.3, FileKit 0.17.1,
Coil 3.7.0, lifecycle 2.11.0, navigation 2.10.0, coroutines 1.11.0, serialization 1.13.0), Google Maven (AGP 9.4.1/9.5.3,
activity-compose 1.13.1), services.gradle.org (Gradle 9.8.1), kotlinlang.org KGP compatibility table and AGP 9 KMP migration guide,
developer.android.com AGP 9.4 release notes, FileKit camera-picker docs.
