"""Money helpers (backend-design §4.3). Frozen interface."""

import re
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation

TWO, THREE = Decimal("0.01"), Decimal("0.001")
TOLERANCE = Decimal("1.00")
_STRIP = re.compile(r"[^\d.\-]")  # removes currency symbols, Rs, INR, $, commas, spaces etc.
# dots that are not decimal points: right after a letter ("Rs.") or not followed by a digit
_STRAY_DOT = re.compile(r"(?<=[A-Za-z])\.|\.(?!\d)")


def to_decimal(v) -> Decimal | None:
    """float/int/str/Decimal -> Decimal; None/''/garbage -> None. Strings may carry
    currency symbols and thousands separators ('Rs. 1,18,000.50')."""
    if v is None or isinstance(v, bool):
        return None
    if isinstance(v, Decimal):
        return v
    if isinstance(v, (int, float)):
        return Decimal(str(v))
    s = _STRIP.sub("", _STRAY_DOT.sub("", str(v)))
    if s in ("", "-", ".", "-."):
        return None
    try:
        return Decimal(s)
    except InvalidOperation:
        return None


def q2(d: Decimal | None) -> Decimal | None:
    return None if d is None else d.quantize(TWO, rounding=ROUND_HALF_UP)


def q3(d: Decimal | None) -> Decimal | None:
    return None if d is None else d.quantize(THREE, rounding=ROUND_HALF_UP)


def fmt2(d: Decimal | None) -> str:
    return "null" if d is None else f"{q2(d):.2f}"
