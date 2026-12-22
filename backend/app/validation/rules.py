"""Deterministic validation rules (backend-design §4.10 + §6).

All amounts are Decimal. A mismatch means abs(diff) > TOLERANCE (strictly greater), so a
difference of exactly 1.00 passes and 1.01 fails. Every rule returns list[Issue]; issue order
is deterministic (rule order, then field order / line index). Every issue routes the invoice
to needs_review.
"""

import re
from collections.abc import Iterable
from datetime import date
from decimal import Decimal
from typing import Literal

from app.core.money import TOLERANCE, fmt2
from app.schemas import FIELD_KEYS, InvoiceFields, Issue

TOL = TOLERANCE
GSTIN_RE = re.compile(r"^\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")
DATE_RE = re.compile(r"\d{4}-\d{2}-\d{2}")
CURRENCY_RE = re.compile(r"[A-Z]{3}")
REQUIRED_SCALARS = ("vendor_name", "invoice_number", "invoice_date", "currency", "total")


def _blank(v) -> bool:
    return v is None or (isinstance(v, str) and not v.strip())


def _mismatch(a: Decimal, b: Decimal) -> bool:
    return abs(a - b) > TOL


def fmt_qty(q: Decimal) -> str:
    """Quantity display: 3, 2.5 (no trailing zeros, never exponent notation)."""
    return format(q.normalize(), "f")


def _line_amounts(f: InvoiceFields) -> list[Decimal] | None:
    """All line amounts if there is at least one line item and none is null, else None."""
    if not f.line_items or any(li.amount is None for li in f.line_items):
        return None
    return [li.amount for li in f.line_items]


# 1
def check_extraction_errors(errors: Iterable[str]) -> list[Issue]:
    return [
        Issue(field=key, code="extraction_failed",
              message=f"Model returned an unreadable value for {key}")
        for key in errors
    ]


# 2
def check_required(f: InvoiceFields, extraction_errors: Iterable[str] = ()) -> list[Issue]:
    issues = [
        Issue(field=key, code="missing_field", message=f"{key} is required but missing")
        for key in REQUIRED_SCALARS
        if _blank(getattr(f, key))
    ]
    if not f.line_items:
        issues.append(Issue(field="line_items", code="missing_field",
                            message="At least one line item is required"))
    already = set(extraction_errors)
    for i, li in enumerate(f.line_items):
        key = f"line_items[{i}].amount"
        if li.amount is None and key not in already:
            issues.append(Issue(field=key, code="missing_field",
                                message=f"Line {i + 1}: amount is required but missing"))
    return issues


# 3
def check_line_amounts(f: InvoiceFields) -> list[Issue]:
    issues = []
    for i, li in enumerate(f.line_items):
        q, p, a = li.quantity, li.unit_price, li.amount
        if q is None or p is None or a is None:
            continue
        qp = q * p
        if _mismatch(qp, a):
            issues.append(Issue(
                field=f"line_items[{i}].amount", code="line_amount_mismatch",
                message=(f"Line {i + 1}: quantity ({fmt_qty(q)}) x unit_price ({fmt2(p)}) "
                         f"= {fmt2(qp)}, but amount is {fmt2(a)}"),
            ))
    return issues


# 4
def check_subtotal(f: InvoiceFields) -> list[Issue]:
    amounts = _line_amounts(f)
    if f.subtotal is None or amounts is None:
        return []
    s = sum(amounts, Decimal(0))
    if _mismatch(s, f.subtotal):
        return [Issue(field="subtotal", code="subtotal_mismatch",
                      message=f"Sum of line amounts is {fmt2(s)}, but subtotal is "
                              f"{fmt2(f.subtotal)}")]
    return []


# 5
def check_total(f: InvoiceFields) -> list[Issue]:
    if f.total is None:
        return []
    tax = f.tax_total if f.tax_total is not None else Decimal(0)
    if f.subtotal is not None:
        exp = f.subtotal + tax
        if _mismatch(exp, f.total):
            return [Issue(field="total", code="total_mismatch",
                          message=f"subtotal ({fmt2(f.subtotal)}) + tax_total ({fmt2(tax)}) "
                                  f"= {fmt2(exp)}, but total is {fmt2(f.total)}")]
        return []
    amounts = _line_amounts(f)
    if amounts is None:
        return []
    s = sum(amounts, Decimal(0))
    exp = s + tax
    if _mismatch(exp, f.total):
        return [Issue(field="total", code="total_mismatch",
                      message=f"sum of line amounts ({fmt2(s)}) + tax_total ({fmt2(tax)}) "
                              f"= {fmt2(exp)}, but total is {fmt2(f.total)}")]
    return []


# 6
def check_gstin(f: InvoiceFields) -> list[Issue]:
    v = f.vendor_gstin
    if _blank(v) or GSTIN_RE.fullmatch(v):
        return []
    return [Issue(field="vendor_gstin", code="invalid_gstin",
                  message=f"GSTIN '{v}' does not match the 15-character GSTIN format")]


def parse_iso_date(v: str) -> date | None:
    if not DATE_RE.fullmatch(v):
        return None
    try:
        return date.fromisoformat(v)
    except ValueError:
        return None


# 7
def check_date(f: InvoiceFields, today: date) -> list[Issue]:
    v = f.invoice_date
    if _blank(v):  # missing/blank is reported by check_required
        return []
    d = parse_iso_date(v)
    if d is None:
        return [Issue(field="invoice_date", code="invalid_date",
                      message=f"invoice_date '{v}' is not a valid yyyy-mm-dd date")]
    if d > today:
        return [Issue(field="invoice_date", code="future_date",
                      message=f"invoice_date {d.isoformat()} is after today "
                              f"({today.isoformat()})")]
    return []


# 8
def check_currency(f: InvoiceFields) -> list[Issue]:
    v = f.currency
    if _blank(v) or CURRENCY_RE.fullmatch(v):
        return []
    return [Issue(field="currency", code="invalid_currency",
                  message=f"currency '{v}' is not a 3-letter ISO 4217 code")]


# 9
def check_confidence(f: InvoiceFields, conf: dict[str, float], threshold: float) -> list[Issue]:
    issues = []
    for key in FIELD_KEYS:
        c = conf.get(key)
        if c is None or c >= threshold:
            continue
        value = getattr(f, key)
        present = bool(value) if key == "line_items" else value is not None
        if present:
            issues.append(Issue(
                field=key, code="low_confidence",
                message=f"Model confidence for {key} is {c:.2f} (threshold {threshold:.2f})",
            ))
    return issues


def validate_invoice(
    fields: InvoiceFields,
    confidence: dict[str, float],
    extraction_errors: list[str],
    *,
    today: date,
    threshold: float = 0.7,
) -> list[Issue]:
    return [
        *check_extraction_errors(extraction_errors),
        *check_required(fields, extraction_errors),
        *check_line_amounts(fields),
        *check_subtotal(fields),
        *check_total(fields),
        *check_gstin(fields),
        *check_date(fields, today),
        *check_currency(fields),
        *check_confidence(fields, confidence, threshold),
    ]


def route_status(issues: list[Issue]) -> Literal["auto_approved", "needs_review"]:
    return "needs_review" if issues else "auto_approved"
