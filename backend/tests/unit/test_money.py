from decimal import Decimal

import pytest

from app.core.money import fmt2, q2, q3, to_decimal


@pytest.mark.parametrize(
    ("raw", "expected"),
    [
        ("Rs. 1,18,000.50", Decimal("118000.50")),
        ("₹ 2,360.00", Decimal("2360.00")),
        ("$1,200", Decimal(1200)),
        ("Rs.100", Decimal(100)),
        ("-12.5", Decimal("-12.5")),
        (1180, Decimal(1180)),
        (0.1, Decimal("0.1")),
        (Decimal("3.14"), Decimal("3.14")),
    ],
)
def test_to_decimal_parses(raw, expected):
    assert to_decimal(raw) == expected


@pytest.mark.parametrize("raw", [None, "", "-", ".", "abc", True, False])
def test_to_decimal_rejects(raw):
    assert to_decimal(raw) is None


def test_q2_rounds_half_up():
    assert q2(Decimal("0.125")) == Decimal("0.13")
    assert q2(Decimal("2.675")) == Decimal("2.68")
    assert q2(Decimal("-0.125")) == Decimal("-0.13")
    assert q2(None) is None


def test_q3_rounds_half_up():
    assert q3(Decimal("2.5005")) == Decimal("2.501")
    assert q3(None) is None


def test_fmt2():
    assert fmt2(Decimal(8850)) == "8850.00"
    assert fmt2(Decimal("0.125")) == "0.13"
    assert fmt2(None) == "null"
