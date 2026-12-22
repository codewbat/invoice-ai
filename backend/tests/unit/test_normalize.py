from decimal import Decimal

import pytest

from app.graph.normalize import OutputSchemaError, normalize_output, normalize_scalar
from app.llm.fake import CANNED


def test_canned_round_trip():
    f, conf, errs = normalize_output(CANNED[0])
    assert errs == []
    assert f.vendor_name == "Sharma Traders Pvt Ltd"
    assert f.total == Decimal("8850.00") and f.line_items[0].quantity == Decimal("10.000")
    assert conf["vendor_gstin"] == 0.95 and len(conf) == 9


@pytest.mark.parametrize("raw", [[], "x", None, 1, {}, {"foo": 1, "confidence": {}}])
def test_schema_error(raw):
    with pytest.raises(OutputSchemaError):
        normalize_output(raw)


def test_single_known_key_is_enough():
    f, conf, errs = normalize_output({"total": 5})
    assert f.total == Decimal("5.00") and f.line_items == [] and conf == {} and errs == []


def test_strings_cleaned_and_truncated():
    f, _, _ = normalize_output({
        "vendor_name": "  Acme \n  Corp  ", "invoice_number": "   ", "line_items": [
            {"description": "x" * 600, "quantity": 1, "unit_price": 1, "amount": 1}],
    })
    assert f.vendor_name == "Acme Corp" and f.invoice_number is None
    assert len(f.line_items[0].description) == 500
    f, _, _ = normalize_output({"vendor_name": "y" * 400, "invoice_number": 12345})
    assert len(f.vendor_name) == 300 and f.invoice_number == "12345"


def test_gstin_cleanup():
    f, _, _ = normalize_output({"vendor_gstin": " 27aapfu0939f1zv "})
    assert f.vendor_gstin == "27AAPFU0939F1ZV"
    f, _, _ = normalize_output({"vendor_gstin": "27-AAPFU 0939-F1ZV"})
    assert f.vendor_gstin == "27AAPFU0939F1ZV"
    f, _, _ = normalize_output({"vendor_gstin": " "})
    assert f.vendor_gstin is None


@pytest.mark.parametrize("raw,exp", [
    ("Rs", "INR"), ("rs.", "INR"), ("₹", "INR"), ("INR.", "INR"), ("Rupees", "INR"),
    ("rupee", "INR"), ("$", "USD"), ("€", "EUR"), ("£", "GBP"), (" usd ", "USD"),
    ("dollars", "DOLLARS"), ("", None), (None, None),
])
def test_currency_map(raw, exp):
    f, _, _ = normalize_output({"currency": raw})
    assert f.currency == exp


@pytest.mark.parametrize("raw,exp", [
    ("2026-03-05", "2026-03-05"),
    ("05/03/2026", "2026-03-05"),
    ("05-03-2026", "2026-03-05"),
    ("05.03.2026", "2026-03-05"),
    ("05/03/26", "2026-03-05"),
    ("5 Mar 2026", "2026-03-05"),
    ("5 March 2026", "2026-03-05"),
    ("05-Mar-2026", "2026-03-05"),
    ("Mar 5, 2026", "2026-03-05"),
    ("March 5, 2026", "2026-03-05"),
    ("2026/03/05", "2026-03-05"),
    ("sometime in March", "sometime in March"),
    ("2026-13-45", "2026-13-45"),  # ISO shape kept as-is; validation flags it
    ("", None),
])
def test_dates(raw, exp):
    f, _, errs = normalize_output({"invoice_date": raw})
    assert f.invoice_date == exp and errs == []


def test_money_parsing_and_bad_values():
    f, _, errs = normalize_output({
        "subtotal": "Rs. 1,18,000.50", "tax_total": "abc", "total": 100.005,
    })
    assert f.subtotal == Decimal("118000.50")
    assert f.tax_total is None
    assert f.total == Decimal("100.01")  # half-up
    assert errs == ["tax_total"]


@pytest.mark.parametrize("bad", ["abc", True, [1, 2], {"v": 1}, "NaN", float("inf")])
def test_unusable_money(bad):
    f, _, errs = normalize_output({"total": bad})
    assert f.total is None and errs == ["total"]


def test_blank_money_string_is_null_not_error():
    f, _, errs = normalize_output({"total": "  "})
    assert f.total is None and errs == []


def test_unusable_text_type():
    f, _, errs = normalize_output({"vendor_name": {"a": 1}, "currency": ["INR"]})
    assert f.vendor_name is None and f.currency is None
    assert errs == ["vendor_name", "currency"]


def test_line_items_rules():
    f, _, errs = normalize_output({"line_items": None})
    assert f.line_items == [] and errs == []
    f, _, errs = normalize_output({"total": 1})
    assert f.line_items == [] and errs == []
    f, _, errs = normalize_output({"line_items": "two chairs"})
    assert f.line_items == [] and errs == ["line_items"]
    f, _, errs = normalize_output({"line_items": [
        "junk",
        {"description": None, "quantity": None, "unit_price": None, "amount": None},
        {"description": "Chair", "quantity": "2.5", "unit_price": "400", "amount": "abc"},
        7,
        {"description": "Lamp", "quantity": 1, "unit_price": 800, "amount": 800, "extra": 1},
    ]})
    assert [i.description for i in f.line_items] == ["Chair", "Lamp"]
    assert f.line_items[0].quantity == Decimal("2.500")
    assert f.line_items[0].amount is None
    assert errs == ["line_items[0].amount", "line_items"]


def test_all_bad_line_values_dropped_with_no_dangling_errors():
    f, _, errs = normalize_output({"line_items": [
        {"description": "", "quantity": "x", "unit_price": None, "amount": None},
        {"description": "Ok", "quantity": 1, "unit_price": 1, "amount": "y"},
    ]})
    assert len(f.line_items) == 1
    assert errs == ["line_items[0].amount"]  # index refers to the kept item


def test_confidence_rules():
    _, conf, _ = normalize_output({"total": 1, "confidence": {
        "total": 1.7, "subtotal": -0.2, "currency": 0.876, "vendor_name": "high",
        "tax_total": True, "unknown": 0.5, "invoice_date": 1,
    }})
    assert conf == {"total": 1.0, "subtotal": 0.0, "currency": 0.88, "invoice_date": 1.0}
    _, conf, _ = normalize_output({"total": 1, "confidence": [0.9]})
    assert conf == {}


def test_input_not_mutated():
    import copy

    raw = copy.deepcopy(CANNED[2])
    before = copy.deepcopy(raw)
    normalize_output(raw)
    assert raw == before


@pytest.mark.parametrize("key,val,exp", [
    ("vendor_name", "  Acme   Ltd ", "Acme Ltd"),
    ("vendor_name", "   ", None),
    ("invoice_number", " INV - 1 ", "INV - 1"),
    ("vendor_gstin", "27aapfu0939f1zv", "27AAPFU0939F1ZV"),
    ("vendor_gstin", "", None),
    ("currency", "rs.", "INR"),
    ("currency", " ", None),
    ("invoice_date", "05/03/2026", "2026-03-05"),
    ("invoice_date", "garbage", "garbage"),
    ("total", Decimal("5.00"), Decimal("5.00")),
    ("subtotal", None, None),
    ("vendor_name", None, None),
    ("line_items", [], []),
    ("whatever", "  x ", "  x "),
])
def test_normalize_scalar(key, val, exp):
    assert normalize_scalar(key, val) == exp
