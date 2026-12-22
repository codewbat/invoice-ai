"""Unit tests for app.validation.rules (backend-design §6, §10)."""

import json
from datetime import date

import pytest

from app.core.config import REPO_DIR
from app.schemas import FIELD_KEYS, InvoiceFields
from app.validation import rules
from app.validation.rules import route_status, validate_invoice

TODAY = date(2026, 12, 22)
HIGH = {k: 0.95 for k in FIELD_KEYS}


def make(**over) -> InvoiceFields:
    base = {
        "vendor_name": "Sharma Traders Pvt Ltd",
        "vendor_gstin": "27AAPFU0939F1ZV",
        "invoice_number": "ST/2026/1042",
        "invoice_date": "2026-12-15",
        "currency": "INR",
        "line_items": [
            {"description": "Paper", "quantity": 10, "unit_price": 500, "amount": 5000},
            {"description": "Toner", "quantity": 2, "unit_price": 1250, "amount": 2500},
        ],
        "subtotal": 7500,
        "tax_total": 1350,
        "total": 8850,
    }
    base.update(over)
    return InvoiceFields.model_validate(base)


def codes(issues):
    return [(i.code, i.field) for i in issues]


def run(f, conf=None, errors=None, today=TODAY):
    return validate_invoice(f, HIGH if conf is None else conf, errors or [], today=today)


# ---------- happy path / routing ----------

def test_valid_invoice_has_no_issues():
    assert run(make()) == []
    assert route_status([]) == "auto_approved"


def test_route_status_needs_review_when_any_issue():
    assert route_status(run(make(total=9999))) == "needs_review"


# ---------- 1 extraction errors ----------

def test_extraction_errors_one_issue_per_key():
    f = make(subtotal=None)
    issues = rules.check_extraction_errors(["subtotal", "line_items[1].amount"])
    assert codes(issues) == [("extraction_failed", "subtotal"),
                             ("extraction_failed", "line_items[1].amount")]
    assert issues[0].message == "Model returned an unreadable value for subtotal"
    assert run(f, errors=["subtotal"])[0].code == "extraction_failed"


# ---------- 2 required ----------

@pytest.mark.parametrize(
    ("key", "value"),
    [(k, v) for k in ["vendor_name", "invoice_number", "invoice_date", "currency"]
     for v in [None, "", "   "]] + [("total", None)],
)
def test_required_scalar_missing_or_blank(key, value):
    issues = rules.check_required(make(**{key: value}))
    assert codes(issues) == [("missing_field", key)]
    assert issues[0].message == f"{key} is required but missing"


def test_optional_fields_may_be_null():
    f = make(vendor_gstin=None, tax_total=None, subtotal=None, total=7500)
    assert run(f) == []


def test_empty_line_items_missing():
    issues = rules.check_required(make(line_items=[]))
    assert codes(issues) == [("missing_field", "line_items")]
    assert issues[0].message == "At least one line item is required"


def test_line_amount_none_is_missing_field():
    f = make(line_items=[{"description": "A", "quantity": 1, "unit_price": 5, "amount": 5},
                         {"description": "B", "quantity": 2, "unit_price": None,
                          "amount": None}],
             subtotal=5, tax_total=0, total=5)
    issues = run(f)
    assert codes(issues) == [("missing_field", "line_items[1].amount")]
    assert issues[0].message == "Line 2: amount is required but missing"


def test_line_amount_none_not_duplicated_when_in_extraction_errors():
    f = make(line_items=[{"description": "A", "quantity": 1, "unit_price": 5, "amount": None}],
             subtotal=5, tax_total=0, total=5)
    issues = run(f, errors=["line_items[0].amount"])
    assert codes(issues) == [("extraction_failed", "line_items[0].amount")]


# ---------- 3 line amounts ----------

def _one_line(q, p, a):
    return make(line_items=[{"description": "X", "quantity": q, "unit_price": p, "amount": a}],
                subtotal=a, tax_total=0, total=a)


def test_line_amount_boundary_1_00_passes():
    assert rules.check_line_amounts(_one_line(2, 100, 201.00)) == []
    assert rules.check_line_amounts(_one_line(2, 100, 199.00)) == []


def test_line_amount_boundary_1_01_fails():
    issues = rules.check_line_amounts(_one_line(2, 100, 201.01))
    assert codes(issues) == [("line_amount_mismatch", "line_items[0].amount")]
    assert issues[0].message == ("Line 1: quantity (2) x unit_price (100.00) = 200.00, "
                                 "but amount is 201.01")


def test_line_amount_fractional_quantity_display():
    issues = rules.check_line_amounts(_one_line(2.5, 10, 30))
    assert issues[0].message == ("Line 1: quantity (2.5) x unit_price (10.00) = 25.00, "
                                 "but amount is 30.00")


def test_line_amount_skipped_when_any_part_null():
    assert rules.check_line_amounts(_one_line(None, 10, 30)) == []
    assert rules.check_line_amounts(_one_line(2, None, 30)) == []


# ---------- 4 subtotal ----------

def test_subtotal_boundary():
    assert rules.check_subtotal(make(subtotal=7501.00)) == []
    assert rules.check_subtotal(make(subtotal=7499.00)) == []
    issues = rules.check_subtotal(make(subtotal=7501.01))
    assert codes(issues) == [("subtotal_mismatch", "subtotal")]
    assert issues[0].message == "Sum of line amounts is 7500.00, but subtotal is 7501.01"


def test_subtotal_skipped_when_null_or_line_amount_missing():
    assert rules.check_subtotal(make(subtotal=None)) == []
    f = make(line_items=[{"description": "A", "quantity": 1, "unit_price": 5, "amount": None}],
             subtotal=999)
    assert rules.check_subtotal(f) == []
    assert rules.check_subtotal(make(line_items=[], subtotal=999)) == []


# ---------- 5 total ----------

def test_total_boundary():
    assert rules.check_total(make(total=8851.00)) == []
    issues = rules.check_total(make(total=8851.01))
    assert codes(issues) == [("total_mismatch", "total")]
    assert issues[0].message == ("subtotal (7500.00) + tax_total (1350.00) = 8850.00, "
                                 "but total is 8851.01")


def test_total_tax_null_counts_as_zero():
    issues = rules.check_total(make(tax_total=None, total=8850))
    assert issues[0].message == ("subtotal (7500.00) + tax_total (0.00) = 7500.00, "
                                 "but total is 8850.00")
    assert rules.check_total(make(tax_total=None, total=7500)) == []


def test_total_via_line_sum_when_subtotal_null():
    issues = run(make(subtotal=None, total=9000))
    assert codes(issues) == [("total_mismatch", "total")]
    assert issues[0].message == ("sum of line amounts (7500.00) + tax_total (1350.00) "
                                 "= 8850.00, but total is 9000.00")
    assert run(make(subtotal=None, total=8850)) == []


def test_total_skipped_when_nothing_to_compare():
    assert rules.check_total(make(total=None)) == []
    f = make(subtotal=None, total=1,
             line_items=[{"description": "A", "quantity": 1, "unit_price": 5, "amount": None}])
    assert rules.check_total(f) == []


def test_contract_example_total_mismatch_message():
    ex = json.loads((REPO_DIR / "contract/examples/invoice_needs_review.json")
                    .read_text(encoding="utf-8"))
    f = InvoiceFields.model_validate(ex["fields"])
    issues = validate_invoice(f, ex["field_confidence"], [], today=TODAY)
    assert [i.model_dump() for i in issues] == ex["issues"]


def test_contract_example_auto_approved_has_no_issues():
    ex = json.loads((REPO_DIR / "contract/examples/invoice_auto_approved.json")
                    .read_text(encoding="utf-8"))
    f = InvoiceFields.model_validate(ex["fields"])
    assert validate_invoice(f, ex["field_confidence"], [], today=TODAY) == []


# ---------- 6 GSTIN ----------

@pytest.mark.parametrize("v", ["27AAPFU0939F1ZV", "29AABCB1234C1Z5", "07AAACR5055K1Z0", None, ""])
def test_gstin_valid_or_absent(v):
    assert rules.check_gstin(make(vendor_gstin=v)) == []


@pytest.mark.parametrize("v", ["27AAPFU0939F1YV", "27aapfu0939f1zv", "27AAPFU0939F1Z",
                               "27AAPFU0939F0ZV", "XXAAPFU0939F1ZV", "27AAPFU0939F1ZVV"])
def test_gstin_invalid(v):
    issues = rules.check_gstin(make(vendor_gstin=v))
    assert codes(issues) == [("invalid_gstin", "vendor_gstin")]
    assert issues[0].message == f"GSTIN '{v}' does not match the 15-character GSTIN format"


# ---------- 7 date ----------

@pytest.mark.parametrize("v", ["15/12/2026", "2026-13-01", "2026-02-30", "2026-1-5", "Dec 5"])
def test_invalid_date(v):
    issues = rules.check_date(make(invoice_date=v), TODAY)
    assert codes(issues) == [("invalid_date", "invoice_date")]
    assert issues[0].message == f"invoice_date '{v}' is not a valid yyyy-mm-dd date"


def test_future_date_uses_injected_today():
    assert rules.check_date(make(invoice_date="2026-12-22"), TODAY) == []
    issues = rules.check_date(make(invoice_date="2026-12-23"), TODAY)
    assert codes(issues) == [("future_date", "invoice_date")]
    assert issues[0].message == "invoice_date 2026-12-23 is after today (2026-12-22)"
    assert rules.check_date(make(invoice_date="2026-12-23"), date(2027, 1, 1)) == []


def test_date_null_handled_by_required_only():
    assert rules.check_date(make(invoice_date=None), TODAY) == []
    assert codes(run(make(invoice_date=None))) == [("missing_field", "invoice_date")]


# ---------- 8 currency ----------

@pytest.mark.parametrize("v", ["inr", "Rs", "RUPEES", "US$"])
def test_invalid_currency(v):
    issues = rules.check_currency(make(currency=v))
    assert codes(issues) == [("invalid_currency", "currency")]
    assert issues[0].message == f"currency '{v}' is not a 3-letter ISO 4217 code"


@pytest.mark.parametrize("v", ["INR", "USD", "EUR", None])
def test_valid_currency(v):
    assert rules.check_currency(make(currency=v)) == []


# ---------- 9 confidence ----------

def test_low_confidence_below_threshold_only():
    conf = dict(HIGH, vendor_gstin=0.55, total=0.7)  # 0.70 == threshold -> not low
    issues = rules.check_confidence(make(), conf, 0.7)
    assert codes(issues) == [("low_confidence", "vendor_gstin")]
    assert issues[0].message == "Model confidence for vendor_gstin is 0.55 (threshold 0.70)"


def test_low_confidence_not_raised_for_null_field_or_empty_lines():
    conf = dict(HIGH, vendor_gstin=0.1, line_items=0.1)
    assert rules.check_confidence(make(vendor_gstin=None, line_items=[]), conf, 0.7) == []


def test_low_confidence_follows_field_key_order_and_missing_key_ignored():
    conf = {"total": 0.5, "vendor_name": 0.6, "line_items": 0.2}
    issues = rules.check_confidence(make(), conf, 0.7)
    assert [i.field for i in issues] == ["vendor_name", "line_items", "total"]


def test_custom_threshold():
    issues = validate_invoice(make(), dict(HIGH, currency=0.8), [], today=TODAY, threshold=0.9)
    assert codes(issues) == [("low_confidence", "currency")]
    assert issues[0].message == "Model confidence for currency is 0.80 (threshold 0.90)"


# ---------- ordering ----------

def test_issue_order_follows_rule_order():
    f = make(
        vendor_name=None,
        vendor_gstin="BAD",
        invoice_date="2027-01-01",
        currency="rs",
        line_items=[{"description": "A", "quantity": 2, "unit_price": 10, "amount": 25},
                    {"description": "B", "quantity": 1, "unit_price": 10, "amount": 10}],
        subtotal=100,
        tax_total=5,
        total=200,
    )
    conf = dict(HIGH, invoice_number=0.3)
    issues = validate_invoice(f, conf, ["tax_total"], today=TODAY)
    assert codes(issues) == [
        ("extraction_failed", "tax_total"),
        ("missing_field", "vendor_name"),
        ("line_amount_mismatch", "line_items[0].amount"),
        ("subtotal_mismatch", "subtotal"),
        ("total_mismatch", "total"),
        ("invalid_gstin", "vendor_gstin"),
        ("future_date", "invoice_date"),
        ("invalid_currency", "currency"),
        ("low_confidence", "invoice_number"),
    ]
