"""Normaliser (backend-design §5.4): raw model JSON -> (InvoiceFields, confidence, errors).

`raw` comes straight from json.loads (or a fake), so every value may have any JSON type.
Per-field unusable values become None and their key is recorded in extraction_errors; the
validator turns those into `extraction_failed` issues. Only a non-object / unrecognisable
output raises OutputSchemaError (treated as a retryable extraction error by the graph).
"""

import math
import re
from datetime import datetime
from decimal import Decimal
from typing import Any

from app.core.money import q2, q3, to_decimal
from app.schemas import FIELD_KEYS, InvoiceFields, LineItem


class OutputSchemaError(Exception):
    """Model output is not a JSON object or contains none of the invoice field keys."""


# max lengths mirror app.schemas / contract
_MAX_LEN = {
    "vendor_name": 300,
    "vendor_gstin": 30,
    "invoice_number": 100,
    "invoice_date": 40,
    "currency": 10,
    "description": 500,
}
_TEXT_KEYS = ("vendor_name", "invoice_number")
_MONEY_KEYS = ("subtotal", "tax_total", "total")
_WS = re.compile(r"\s+")
_ISO_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_DATE_FORMATS = (
    "%d/%m/%Y", "%d-%m-%Y", "%d.%m.%Y", "%d/%m/%y", "%d %b %Y", "%d %B %Y",
    "%d-%b-%Y", "%b %d, %Y", "%B %d, %Y", "%Y/%m/%d",
)
_CURRENCY_MAP = {
    "RS": "INR", "RS.": "INR", "₹": "INR", "INR.": "INR", "RUPEES": "INR", "RUPEE": "INR",
    "$": "USD", "€": "EUR", "£": "GBP",
}


class _Unusable(Exception):
    """A single value cannot be used (wrong JSON type / unparsable number)."""


def _as_text(v: Any) -> str:
    if isinstance(v, (dict, list)):
        raise _Unusable
    return str(v)


def _clean_text(v: Any, max_len: int) -> str | None:
    if v is None:
        return None
    s = _WS.sub(" ", _as_text(v)).strip()
    return s[:max_len] or None


def _clean_gstin(v: Any) -> str | None:
    if v is None:
        return None
    s = re.sub(r"[\s\-]", "", _as_text(v)).upper()
    return s[: _MAX_LEN["vendor_gstin"]] or None


def _clean_currency(v: Any) -> str | None:
    if v is None:
        return None
    s = _as_text(v).strip().upper()
    if not s:
        return None
    return _CURRENCY_MAP.get(s, s)[: _MAX_LEN["currency"]]


def _clean_date(v: Any) -> str | None:
    if v is None:
        return None
    s = _WS.sub(" ", _as_text(v)).strip()
    if not s:
        return None
    if _ISO_DATE.match(s):
        return s
    for fmt in _DATE_FORMATS:
        try:
            return datetime.strptime(s, fmt).date().isoformat()
        except ValueError:
            continue
    return s[: _MAX_LEN["invoice_date"]]  # kept raw -> validation emits invalid_date


def _to_number(v: Any) -> Decimal | None:
    """None -> None; usable number -> Decimal; anything else -> _Unusable."""
    if v is None:
        return None
    if isinstance(v, bool) or not isinstance(v, (int, float, str, Decimal)):
        raise _Unusable
    if isinstance(v, str) and not v.strip():
        return None  # blank string == not printed
    d = to_decimal(v)
    if d is None or not d.is_finite():
        raise _Unusable
    return d


def normalize_scalar(key: str, value: Any) -> Any:
    """Apply the scalar cleanup rules (2-5) to one key. Used by PATCH (§8.3)."""
    if value is None:
        return None
    try:
        if key in _TEXT_KEYS:
            return _clean_text(value, _MAX_LEN[key])
        if key == "vendor_gstin":
            return _clean_gstin(value)
        if key == "currency":
            return _clean_currency(value)
        if key == "invoice_date":
            return _clean_date(value)
    except _Unusable:
        return value
    return value


def _norm_confidence(raw_conf: Any) -> dict[str, float]:
    if not isinstance(raw_conf, dict):
        return {}
    out: dict[str, float] = {}
    for key in FIELD_KEYS:
        c = raw_conf.get(key)
        if isinstance(c, bool) or not isinstance(c, (int, float)):
            continue
        c = float(c)
        if math.isnan(c):
            continue
        out[key] = round(min(1.0, max(0.0, c)), 2)
    return out


def _norm_line_items(raw_items: Any, errors: list[str]) -> list[LineItem]:
    if raw_items is None:
        return []
    if not isinstance(raw_items, list):
        errors.append("line_items")
        return []
    items: list[LineItem] = []
    dropped_bad = False
    for raw in raw_items:
        if not isinstance(raw, dict):
            dropped_bad = True
            continue
        i = len(items)
        try:
            desc = _clean_text(raw.get("description"), _MAX_LEN["description"])
        except _Unusable:
            desc = None
            errors.append(f"line_items[{i}].description")
        vals: dict[str, Decimal | None] = {}
        for k in ("quantity", "unit_price", "amount"):
            try:
                d = _to_number(raw.get(k))
            except _Unusable:
                d = None
                errors.append(f"line_items[{i}].{k}")
            vals[k] = q3(d) if k == "quantity" else q2(d)
        if desc is None and all(v is None for v in vals.values()):
            # empty row: drop it, and any error keys we just recorded for this index
            errors[:] = [e for e in errors if not e.startswith(f"line_items[{i}].")]
            continue
        items.append(LineItem(description=desc, **vals))
    if dropped_bad:
        errors.append("line_items")
    return items


def normalize_output(raw: dict) -> tuple[InvoiceFields, dict[str, float], list[str]]:
    if not isinstance(raw, dict) or not any(k in raw for k in FIELD_KEYS):
        raise OutputSchemaError("Model output has no recognisable invoice fields")
    errors: list[str] = []
    values: dict[str, Any] = {}

    cleaners = {
        "vendor_name": lambda v: _clean_text(v, _MAX_LEN["vendor_name"]),
        "invoice_number": lambda v: _clean_text(v, _MAX_LEN["invoice_number"]),
        "vendor_gstin": _clean_gstin,
        "currency": _clean_currency,
        "invoice_date": _clean_date,
    }
    for key, fn in cleaners.items():
        try:
            values[key] = fn(raw.get(key))
        except _Unusable:
            values[key] = None
            errors.append(key)

    values["line_items"] = _norm_line_items(raw.get("line_items"), errors)

    for key in _MONEY_KEYS:
        try:
            values[key] = q2(_to_number(raw.get(key)))
        except _Unusable:
            values[key] = None
            errors.append(key)

    fields = InvoiceFields(**values)
    return fields, _norm_confidence(raw.get("confidence")), errors
