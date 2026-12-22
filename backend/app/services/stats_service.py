"""Dashboard stats (backend-design §8.3 GET /stats)."""

import json
import logging
from collections.abc import Iterable
from decimal import Decimal
from pathlib import Path

from pydantic import ValidationError

from app.core.money import q2, to_decimal
from app.db.models import InvoiceRow
from app.schemas import CurrencyTotal, EvalSummary, Stats, StatusCounts

log = logging.getLogger("app.stats")


def load_latest_eval(evals_dir: Path) -> EvalSummary | None:
    """Read evals_dir/results.json (never results.fake.json). Any problem -> None."""
    path = Path(evals_dir) / "results.json"
    if not path.is_file():
        return None
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
        summary = {k: raw[k] for k in EvalSummary.model_fields}
        return EvalSummary.model_validate(summary)
    except (OSError, ValueError, KeyError, TypeError, ValidationError) as e:
        log.warning("ignoring invalid %s: %s", path.name, type(e).__name__)
        return None


def compute_stats(rows: Iterable[InvoiceRow], evals_dir: Path) -> Stats:
    rows = list(rows)
    counts = {"auto_approved": 0, "needs_review": 0, "approved": 0}
    totals: dict[str, Decimal] = {}
    group_counts: dict[str, int] = {}
    for r in rows:
        if r.status in counts:
            counts[r.status] += 1
        total = to_decimal((r.fields or {}).get("total"))
        if total is None:
            continue
        cur = (r.fields or {}).get("currency") or "UNKNOWN"
        totals[cur] = totals.get(cur, Decimal(0)) + total
        group_counts[cur] = group_counts.get(cur, 0) + 1
    currency_totals = [
        CurrencyTotal(currency=c, total=q2(t), invoice_count=group_counts[c])
        for c, t in totals.items()
    ]
    currency_totals.sort(key=lambda ct: (-ct.total, ct.currency))
    avg = round(sum(r.latency_ms for r in rows) / len(rows), 1) if rows else None
    return Stats(
        invoice_count=len(rows),
        by_status=StatusCounts(**counts),
        totals_by_currency=currency_totals,
        avg_latency_ms=avg,
        latest_eval=load_latest_eval(evals_dir),
    )
