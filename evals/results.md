# InvoiceAI eval results

- Run at: 2026-12-22T10:29:59Z
- Model: `gemini-3.5-flash-lite` (provider `gemini`)
- Invoices: 20 · failures: 0
- Dataset sha256: `1ce5beed670e4f2a…` · git commit: `5939362`

| Metric | Value |
|---|---|
| Field accuracy (non-null ground truth, normalised) | 100.0% |
| Field accuracy (all fields, null == null counts) | 100.0% |
| Line-item F1 | 100.0% |
| Routing precision (needs_review) | 100.0% |
| Routing recall (needs_review) | 100.0% |
| Routing accuracy | 100.0% |
| Latency mean / p50 / p95 | 5363 ms / 3847 ms / 12341 ms |

## Per field

| Field | n (non-null) | exact | normalised | n (all) | exact (all) | normalised (all) |
|---|---|---|---|---|---|---|
| vendor_name | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| vendor_gstin | 14 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| invoice_number | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| invoice_date | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| currency | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| subtotal | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| tax_total | 16 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |
| total | 20 | 100.0% | 100.0% | 20 | 100.0% | 100.0% |

## Misrouted invoices

None.
