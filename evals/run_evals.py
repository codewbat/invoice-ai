"""Eval runner (backend-design §9.4). Runs the exact production pipeline over evals/data.

Usage (from backend/):
  uv run python ../evals/run_evals.py [--provider auto|fake|gemini] [--data DIR] [--limit N]
                                      [--delay S] [--out-prefix P]

Honesty rules (which files get written; P defaults to <repo>/evals/results):
  provider fake                                  -> P.fake.json / P.fake.md
  real provider with --limit or a non-default --data -> P.partial.json / P.partial.md
  real provider over the full default dataset    -> P.json / P.md   (read by GET /stats)
  real provider where any invoice failed to extract (API errors, quota)
                                                 -> P.incomplete.json / P.incomplete.md
No number in any results file is typed by hand: everything comes from this script.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
import time
from datetime import UTC, datetime
from pathlib import Path

EVALS_DIR = Path(__file__).resolve().parent
REPO_DIR = EVALS_DIR.parent
BACKEND_DIR = REPO_DIR / "backend"
DEFAULT_DATA = EVALS_DIR / "data"
DEFAULT_PREFIX = EVALS_DIR / "results"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))
if str(EVALS_DIR) not in sys.path:
    sys.path.insert(0, str(EVALS_DIR))

import metrics
from metrics import SCALAR, field_match, match_line_items, percentile, prf

FAKE_BANNER = ("Demo mode — FakeProvider echoes ground truth; these numbers test the pipeline, "
               "not the model.")
PARTIAL_BANNER = ("Partial run (--limit or non-default --data); not shown on the dashboard.")
INCOMPLETE_BANNER = ("Incomplete run: some invoices failed to extract (API errors or quota), "
                     "so these numbers are not published to the dashboard.")


def r4(x: float | None) -> float | None:
    return None if x is None else round(x, 4)


# ---------------------------------------------------------------- pure helpers


def output_suffix(provider: str, *, limit: int | None, data_dir: Path,
                  default_data: Path = DEFAULT_DATA, failures: int = 0) -> str:
    """'' (results.json), '.fake', '.partial' or '.incomplete' — see the honesty rules above."""
    if provider == "fake":
        return ".fake"
    if limit is not None or data_dir.resolve() != default_data.resolve():
        return ".partial"
    if failures:
        return ".incomplete"
    return ""


def dataset_sha256(gt_paths: list[Path]) -> str:
    h = hashlib.sha256()
    for p in sorted(gt_paths, key=lambda x: x.name):
        h.update(p.read_bytes())
        gt = json.loads(p.read_text(encoding="utf-8"))
        img = p.parent / gt["file"]
        if img.is_file():
            h.update(img.read_bytes())
    return h.hexdigest()


def git_commit() -> str:
    try:
        out = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=REPO_DIR,
                             capture_output=True, text=True, timeout=10, check=False)
        return out.stdout.strip() if out.returncode == 0 and out.stdout.strip() else "unknown"
    except (OSError, subprocess.SubprocessError):
        return "unknown"


def score_invoice(gt: dict, pred_fields: dict | None, status: str | None,
                  issue_codes: list[str], latency_ms: int) -> dict:
    """One evaluated invoice. pred_fields None = extraction failed (everything wrong,
    predicted status needs_review, 0 TP line items)."""
    truth = gt["fields"]
    failed = pred_fields is None
    exact, normalized, field_correct = {}, {}, {}
    for key in SCALAR:
        t = truth.get(key)
        p = None if failed else pred_fields.get(key)
        exact[key] = (not failed) and field_match(key, p, t, normalized=False)
        normalized[key] = (not failed) and field_match(key, p, t, normalized=True)
        if t is not None:
            field_correct[key] = normalized[key]
    truth_lines = truth.get("line_items") or []
    if failed:
        tp, n_pred, n_truth = 0, 0, len(truth_lines)
    else:
        tp, n_pred, n_truth = match_line_items(pred_fields.get("line_items") or [], truth_lines)
    return {
        "id": gt["id"],
        "expected_status": gt["expected_status"],
        "status": "needs_review" if failed else status,
        "issue_codes": issue_codes,
        "field_correct": field_correct,
        "line_tp": tp,
        "n_pred": n_pred,
        "n_truth": n_truth,
        "latency_ms": latency_ms,
        "failed": failed,
        # kept for per_field aggregation, dropped from the written per_invoice entries
        "_exact": exact,
        "_normalized": normalized,
        "_truth_null": {k: truth.get(k) is None for k in SCALAR},
    }


def build_report(scored: list[dict], *, provider: str, model: str, run_at: str,
                 dataset_sha: str, commit: str) -> dict:
    per_field = {}
    all_norm = []
    for key in SCALAR:
        nn = [s for s in scored if not s["_truth_null"][key]]

        def acc(rows, kind, key=key):
            return r4(sum(r[kind][key] for r in rows) / len(rows)) if rows else None

        per_field[key] = {
            "non_null": {"exact": acc(nn, "_exact"), "normalized": acc(nn, "_normalized"),
                         "n": len(nn)},
            "all": {"exact": acc(scored, "_exact"), "normalized": acc(scored, "_normalized"),
                    "n": len(scored)},
        }
        all_norm += [s["_normalized"][key] for s in scored]

    per_invoice = [{k: v for k, v in s.items() if not k.startswith("_") and k != "failed"}
                   for s in scored]
    head = metrics.headline_from_per_invoice(per_invoice)
    tp = sum(s["line_tp"] for s in scored)
    n_pred = sum(s["n_pred"] for s in scored)
    n_truth = sum(s["n_truth"] for s in scored)
    p, r, f = prf(tp, n_pred, n_truth)
    routing = metrics.routing_metrics([(s["expected_status"], s["status"]) for s in scored])
    lat = [s["latency_ms"] for s in scored]
    return {
        "run_at": run_at,
        "model": model,
        "provider": provider,
        "invoice_count": len(scored),
        "field_accuracy": head["field_accuracy"],
        "line_item_f1": head["line_item_f1"],
        "routing_accuracy": head["routing_accuracy"],
        "field_accuracy_all": r4(sum(all_norm) / len(all_norm)) if all_norm else 0.0,
        "dataset_sha256": dataset_sha,
        "git_commit": commit,
        "per_field": per_field,
        "line_items": {"precision": r4(p), "recall": r4(r), "f1": r4(f)},
        "routing": {"precision": r4(routing["precision"]), "recall": r4(routing["recall"]),
                    "accuracy": r4(routing["accuracy"]), "confusion": routing["confusion"]},
        "latency_ms": {"mean": r4(sum(lat) / len(lat)) if lat else None,
                       "p50": r4(percentile(lat, 50)), "p95": r4(percentile(lat, 95))},
        "failures": sum(1 for s in scored if s["failed"]),
        "per_invoice": per_invoice,
    }


def _pct(x: float | None) -> str:
    return "n/a" if x is None else f"{x * 100:.1f}%"


def render_markdown(report: dict, suffix: str) -> str:
    lines = ["# InvoiceAI eval results", ""]
    if suffix == ".fake":
        lines += [f"> {FAKE_BANNER}", ""]
    elif suffix == ".partial":
        lines += [f"> {PARTIAL_BANNER}", ""]
    elif suffix == ".incomplete":
        lines += [f"> {INCOMPLETE_BANNER}", ""]
    lat = report["latency_ms"]
    latency = " / ".join("n/a" if lat[k] is None else f"{lat[k]:.0f} ms"
                         for k in ("mean", "p50", "p95"))
    rt = report["routing"]
    lines += [
        f"- Run at: {report['run_at']}",
        f"- Model: `{report['model']}` (provider `{report['provider']}`)",
        f"- Invoices: {report['invoice_count']} · failures: {report['failures']}",
        (f"- Dataset sha256: `{report['dataset_sha256'][:16]}…` · git commit: "
         f"`{report['git_commit']}`"),
        "",
        "| Metric | Value |",
        "|---|---|",
        ("| Field accuracy (non-null ground truth, normalised) | "
         f"{_pct(report['field_accuracy'])} |"),
        ("| Field accuracy (all fields, null == null counts) | "
         f"{_pct(report['field_accuracy_all'])} |"),
        f"| Line-item F1 | {_pct(report['line_item_f1'])} |",
        f"| Routing precision (needs_review) | {_pct(rt['precision'])} |",
        f"| Routing recall (needs_review) | {_pct(rt['recall'])} |",
        f"| Routing accuracy | {_pct(rt['accuracy'])} |",
        "| Latency mean / p50 / p95 | " + latency + " |",
        "",
        "## Per field",
        "",
        "| Field | n (non-null) | exact | normalised | n (all) | exact (all) | normalised (all) |",
        "|---|---|---|---|---|---|---|",
    ]
    for key, v in report["per_field"].items():
        nn, al = v["non_null"], v["all"]
        lines.append(f"| {key} | {nn['n']} | {_pct(nn['exact'])} | {_pct(nn['normalized'])} | "
                     f"{al['n']} | {_pct(al['exact'])} | {_pct(al['normalized'])} |")
    mis = [p for p in report["per_invoice"] if p["status"] != p["expected_status"]]
    lines += ["", "## Misrouted invoices", ""]
    if not mis:
        lines.append("None.")
    for p in mis:
        lines.append(f"- {p['id']}: expected `{p['expected_status']}`, got `{p['status']}` "
                     f"(issues: {', '.join(p['issue_codes']) or 'none'})")
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------- runner


def _load_gts(data_dir: Path, limit: int | None) -> list[tuple[Path, dict]]:
    paths = sorted(data_dir.glob("*.json"), key=lambda p: p.name)
    gts = []
    for p in paths:
        gt = json.loads(p.read_text(encoding="utf-8"))
        if isinstance(gt, dict) and "fields" in gt and "file" in gt:
            gt.setdefault("id", Path(gt["file"]).stem)
            gts.append((p, gt))
    return gts[:limit] if limit is not None else gts


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Run the InvoiceAI eval set.")
    ap.add_argument("--provider", choices=["auto", "fake", "gemini"], default="auto")
    ap.add_argument("--data", type=Path, default=DEFAULT_DATA)
    ap.add_argument("--limit", type=int, default=None)
    ap.add_argument("--delay", type=float, default=None,
                    help="seconds between calls (default 4.0 for gemini, 0 for fake)")
    ap.add_argument("--out-prefix", type=Path, default=DEFAULT_PREFIX,
                    help="output path prefix; the honesty suffix is always appended")
    args = ap.parse_args(argv)
    if args.limit is not None and args.limit < 1:
        ap.error("--limit must be >= 1")
    if hasattr(sys.stdout, "reconfigure"):  # Windows consoles default to cp1252
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    from app.core.config import Settings
    from app.core.exceptions import CorruptFileError, ExtractionFailedError
    from app.graph.build import InvoicePipeline
    from app.llm.factory import make_provider
    from app.services.sniff import sniff_mime

    settings = Settings(llm_provider=args.provider)
    provider_name = settings.resolved_provider
    if provider_name == "fake":
        from app.llm.fake import FakeProvider

        provider = FakeProvider(args.data, settings.fake_latency_ms)  # index the evaluated dir
    else:
        provider = make_provider(settings)
    pipeline = InvoicePipeline(provider, settings)
    delay = args.delay if args.delay is not None else (0.0 if provider_name == "fake" else 4.0)

    gts = _load_gts(args.data, args.limit)
    if not gts:
        print(f"no ground-truth JSON files in {args.data}", file=sys.stderr)
        return 2
    run_at = datetime.now(UTC).replace(microsecond=0).strftime("%Y-%m-%dT%H:%M:%SZ")
    scored, model = [], None
    for i, (path, gt) in enumerate(gts):
        if i and delay > 0:
            time.sleep(delay)
        data = (path.parent / gt["file"]).read_bytes()
        mime = sniff_mime(data)
        t0 = time.perf_counter()
        try:
            if mime is None:
                raise CorruptFileError(f"unsupported file {gt['file']}")
            res = pipeline.run(file_bytes=data, mime_type=mime, file_name=gt["file"])
        except (ExtractionFailedError, CorruptFileError) as e:
            ms = round((time.perf_counter() - t0) * 1000)
            print(f"{gt['id']}: FAILED ({type(e).__name__}: {e})")
            scored.append(score_invoice(gt, None, None, [], ms))
            continue
        ms = round((time.perf_counter() - t0) * 1000)
        model = model or res.model
        s = score_invoice(gt, res.fields.model_dump(mode="json"), res.status,
                          [iss.code for iss in res.issues], ms)
        scored.append(s)
        print(f"{gt['id']}: {res.status:<13} expected {gt['expected_status']:<13} "
              f"fields {sum(s['field_correct'].values())}/{len(s['field_correct'])} "
              f"lines {s['line_tp']}/{s['n_truth']} {ms} ms")

    report = build_report(scored, provider=provider_name, model=model or provider.model_id,
                          run_at=run_at, dataset_sha=dataset_sha256([p for p, _ in gts]),
                          commit=git_commit())
    suffix = output_suffix(provider_name, limit=args.limit, data_dir=args.data,
                           failures=report["failures"])
    out_json = Path(f"{args.out_prefix}{suffix}.json")
    out_md = Path(f"{args.out_prefix}{suffix}.md")
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n",
                        encoding="utf-8")
    md = render_markdown(report, suffix)
    out_md.write_text(md, encoding="utf-8")
    print()
    print(md)
    print(f"wrote {out_json} and {out_md}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
