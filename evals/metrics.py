"""Eval metrics (backend-design §9.3). Pure functions, no app imports."""

import difflib
import re
from decimal import Decimal, InvalidOperation

SCALAR = ["vendor_name", "vendor_gstin", "invoice_number", "invoice_date", "currency",
          "subtotal", "tax_total", "total"]
MONEY = {"subtotal", "tax_total", "total"}
MONEY_EPS = Decimal("0.01")
LINE_DESC_RATIO = 0.8

_NON_ALNUM = re.compile(r"[\W_]+", re.UNICODE)
_ID_STRIP = re.compile(r"[\s\-/]+")


def norm_text(s) -> str | None:
    """casefold, remove non-alphanumerics; '' -> None."""
    if s is None:
        return None
    out = _NON_ALNUM.sub("", str(s).casefold())
    return out or None


def norm_id(s) -> str | None:
    """upper, remove spaces, '-' and '/'; '' -> None."""
    if s is None:
        return None
    out = _ID_STRIP.sub("", str(s).upper())
    return out or None


def _dec(v) -> Decimal | None:
    if v is None or isinstance(v, bool):
        return None
    try:
        return Decimal(str(v))
    except InvalidOperation:
        return None


def money_equal(a, b) -> bool:
    da, db = _dec(a), _dec(b)
    if a is None and b is None:
        return True
    if da is None or db is None:
        return False
    return abs(da - db) <= MONEY_EPS


def field_match(key: str, pred, truth, *, normalized: bool) -> bool:
    if key in MONEY:
        return money_equal(pred, truth)
    if pred is None or truth is None:
        return pred is None and truth is None
    if not normalized:
        return str(pred) == str(truth)
    if key == "vendor_name":
        return norm_text(pred) == norm_text(truth)
    if key in ("vendor_gstin", "invoice_number"):
        return norm_id(pred) == norm_id(truth)
    return str(pred).strip().upper() == str(truth).strip().upper()


def _get(item, name):
    return item.get(name) if isinstance(item, dict) else getattr(item, name, None)


def match_line_items(pred: list, truth: list) -> tuple[int, int, int]:
    """Greedy matching. Returns (tp, n_pred, n_truth)."""
    used: set[int] = set()
    tp = 0
    for t in truth:
        t_desc = norm_text(_get(t, "description")) or ""
        for j, p in enumerate(pred):
            if j in used:
                continue
            p_desc = norm_text(_get(p, "description")) or ""
            ratio = difflib.SequenceMatcher(None, p_desc, t_desc).ratio()
            if ratio >= LINE_DESC_RATIO and money_equal(_get(p, "amount"), _get(t, "amount")) \
                    and _get(t, "amount") is not None:
                used.add(j)
                tp += 1
                break
    return tp, len(pred), len(truth)


def prf(tp: int, n_pred: int, n_truth: int) -> tuple[float, float, float]:
    """Precision, recall, F1. 0/0 -> 1.0 when both are empty."""
    if n_pred == 0 and n_truth == 0:
        return 1.0, 1.0, 1.0
    p = tp / n_pred if n_pred else 0.0
    r = tp / n_truth if n_truth else 0.0
    f = 2 * p * r / (p + r) if (p + r) else 0.0
    return p, r, f


def percentile(values: list[float], pct: float) -> float | None:
    """Linear-interpolated percentile (pct in 0..100); None for an empty list."""
    if not values:
        return None
    xs = sorted(values)
    k = (len(xs) - 1) * pct / 100
    lo = int(k)
    hi = min(lo + 1, len(xs) - 1)
    return xs[lo] + (xs[hi] - xs[lo]) * (k - lo)


def routing_metrics(pairs: list[tuple[str, str]]) -> dict:
    """pairs = (expected_status, predicted_status); positive class = needs_review."""
    tp = fp = fn = tn = 0
    for exp, pred in pairs:
        e, p = exp == "needs_review", pred == "needs_review"
        if e and p:
            tp += 1
        elif p:
            fp += 1
        elif e:
            fn += 1
        else:
            tn += 1
    n = tp + fp + fn + tn
    return {
        "precision": tp / (tp + fp) if (tp + fp) else 0.0,
        "recall": tp / (tp + fn) if (tp + fn) else 0.0,
        "accuracy": (tp + tn) / n if n else 0.0,
        "confusion": {"tp": tp, "fp": fp, "fn": fn, "tn": tn},
    }


def headline_from_per_invoice(per_invoice: list[dict]) -> dict:
    """Recompute the three headline numbers from per_invoice entries (used by the runner and
    by the test that guards the committed results.json against hand edits)."""
    correct = [v for inv in per_invoice for v in inv["field_correct"].values()]
    tp = sum(inv["line_tp"] for inv in per_invoice)
    n_pred = sum(inv["n_pred"] for inv in per_invoice)
    n_truth = sum(inv["n_truth"] for inv in per_invoice)
    routing = routing_metrics([(inv["expected_status"], inv["status"]) for inv in per_invoice])
    return {
        "field_accuracy": round(sum(correct) / len(correct), 4) if correct else 0.0,
        "line_item_f1": round(prf(tp, n_pred, n_truth)[2], 4),
        "routing_accuracy": round(routing["accuracy"], 4),
    }
