"""Seeded synthetic invoice generator (backend-design §9.2).

Usage (from backend/):  uv run python ../evals/generate.py --seed 42 --out ../evals/data [--count N]

Writes inv_XXX.png + inv_XXX.json (ground truth, exactly what is printed). Content (vendors,
items, amounts, dates, errors, layouts) comes from random.Random(seed) only, so it is the same
on every machine. Fonts are looked up on the system, so pixels (and hashes) can differ between
machines: that is why the generated files are committed.

Fixed deliberate errors (only for ids that exist when --count < 20):
  inv_004 total_mismatch (+500)            inv_009 subtotal_mismatch (printed subtotal -250)
  inv_013 line_amount_mismatch (+100)      inv_016 invalid_gstin (14th char Y instead of Z)
  inv_019 total_mismatch (tax omitted from total)
"""

from __future__ import annotations

import argparse
import json
import math
import random
import sys
from dataclasses import dataclass, field
from datetime import date, timedelta
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

EVALS_DIR = Path(__file__).resolve().parent
DEFAULT_OUT = EVALS_DIR / "data"
BASE_COUNT = 20
TWO = Decimal("0.01")

ERRORS: dict[int, tuple[str, str]] = {
    4: ("total_mismatch", "total printed 500 higher than subtotal + tax"),
    9: ("subtotal_mismatch", ("printed subtotal is 250 less than the sum of line amounts; "
                              "total = printed subtotal + tax")),
    13: ("line_amount_mismatch", ("one row amount printed 100 higher than quantity x rate; "
                                  "subtotal = sum of printed amounts")),
    16: ("invalid_gstin", "seller GSTIN printed with 'Y' instead of 'Z' at position 14"),
    19: ("total_mismatch", "tax omitted from the printed total (total = subtotal)"),
}
GST_REQUIRED_IDS = (16, 19)  # these errors need a GSTIN / non-zero tax

# ---------------------------------------------------------------- content pools

IN_VENDORS = [  # name, city, state code, street
    ("Sharma Traders Pvt Ltd", "Mumbai", "27", "14 Kalbadevi Road"),
    ("Gupta Electricals", "Pune", "27", "221 FC Road, Shivajinagar"),
    ("Lakshmi Textiles", "Chennai", "33", "56 Ranganathan Street, T Nagar"),
    ("Bharat Office Mart", "New Delhi", "07", "B-12 Nehru Place"),
    ("Krishna Stationers", "Bengaluru", "29", "88 Avenue Road"),
    ("Patel Hardware & Tools", "Ahmedabad", "24", "9 Relief Road"),
    ("Annapurna Caterers", "Hyderabad", "36", "3-5-120 Himayatnagar"),
    ("Ganga Logistics LLP", "Kolkata", "19", "41 Strand Road"),
    ("Shree Balaji Enterprises", "Jaipur", "08", "17 MI Road"),
    ("Kaveri Tech Solutions", "Mysuru", "29", "402 Vani Vilas Road"),
    ("Deccan Print House", "Hyderabad", "36", "12 Abids Main Road"),
    ("Malabar Spices Co", "Kochi", "32", "Bazaar Road, Mattancherry"),
    ("Sai Computers", "Nagpur", "27", "Shop 7, Sitabuldi Market"),
    ("Rajdhani Furnishers", "New Delhi", "07", "64 Kirti Nagar"),
    ("Coastal Packaging Pvt Ltd", "Visakhapatnam", "37", "Plot 23, Autonagar"),
]
IN_SMALL_VENDORS = [
    ("Anand Xerox & Prints", "Pune", "Shop 3, Deccan Gymkhana"),
    ("Meena Tailoring Works", "Chennai", "22 Usman Road"),
    ("Joshi Tiffin Service", "Nashik", "College Road"),
    ("Raju General Store", "Bhopal", "MP Nagar Zone 2"),
]
BUYERS = [
    ("Acme Industries Pvt Ltd", "Andheri East, Mumbai", "27"),
    ("Infinity Retail LLP", "Koramangala, Bengaluru", "29"),
    ("Zenith Hospitals Ltd", "Banjara Hills, Hyderabad", "36"),
    ("Orbit Software Services", "Salt Lake, Kolkata", "19"),
    ("Vista Constructions", "Gurugram, Haryana", "06"),
]
INTL_VENDORS = {  # currency -> [(name, address line 1, address line 2, tax label, rate %)]
    "USD": [
        ("Northwind Cloud LLC", "500 Pine Street", "Seattle, WA 98101", None, 0),
        ("Bluebird Analytics Inc", "1200 Congress Ave", "Austin, TX 78701", None, 0),
        ("Summit Design Studio", "77 Larimer St", "Denver, CO 80202", None, 0),
    ],
    "EUR": [
        ("Rheinland Maschinen GmbH", "Hohenzollernring 21", "50672 Koeln, Germany", "VAT", 19),
        ("Van Dijk Supplies BV", "Coolsingel 40", "3011 AD Rotterdam, NL", "VAT", 21),
    ],
    "GBP": [
        ("Thames Valley Office Ltd", "18 Friar Street", "Reading RG1 1DB, UK", "VAT", 20),
        ("Harbour & Co Stationers", "5 Corn Street", "Bristol BS1 1HT, UK", "VAT", 20),
    ],
}
IN_ITEMS = [  # description, min price, max price (rupees)
    ("A4 copier paper (ream)", 180, 450), ("Toner cartridge 88A", 900, 2500),
    ("LED tube light 20W", 150, 400), ("Ceiling fan 1200mm", 1500, 3500),
    ("Cotton bedsheet double", 400, 1200), ("Steel almirah 4ft", 6000, 12000),
    ("Office chair ergonomic", 3500, 9000), ("Wireless mouse", 350, 900),
    ("USB keyboard", 400, 1200), ("Printer servicing", 500, 1500),
    ("Basmati rice 25kg bag", 1800, 2800), ("Packing tape 2 inch", 40, 90),
    ("Corrugated box 5-ply", 25, 80), ("Annual maintenance contract", 5000, 25000),
    ("Cat6 ethernet cable (m)", 18, 40), ("Whiteboard markers (box)", 120, 300),
    ("Turmeric powder 1kg", 180, 350), ("Veg thali (catering)", 120, 250),
    ("Transport charges", 800, 5000), ("Laptop 14in i5 16GB", 42000, 65000),
    ("Visiting cards (100 pcs)", 150, 400), ("Extension board 6-way", 300, 750),
]
IN_SMALL_ITEMS = [
    ("Xerox A4 (per page)", 1, 3), ("Spiral binding", 30, 60), ("Shirt stitching", 300, 600),
    ("Blouse alteration", 80, 200), ("Lunch tiffin (monthly)", 1800, 3000),
    ("Notebook 200 pages", 40, 90), ("Lamination A4", 15, 40),
]
INTL_ITEMS = [
    ("Pro plan seat (monthly)", 12, 49), ("Support add-on", 20, 99),
    ("Consulting hours", 85, 180), ("Logo design package", 300, 900),
    ("Cloud storage 1TB", 8, 15), ("Data pipeline setup", 1200, 4000),
    ("Office chair", 120, 350), ("Printer paper (box)", 25, 45),
    ("Standing desk", 300, 650), ("Webinar hosting fee", 150, 500),
    ("Translation (1000 words)", 60, 140), ("Onboarding workshop", 400, 1200),
]
LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
ALNUM = "0123456789" + LETTERS
MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August",
          "September", "October", "November", "December"]
CURRENCY_PREFIX = {"INR": "Rs.", "USD": "$", "EUR": "EUR ", "GBP": "GBP "}
PHONE_PREFIX = {"INR": "+91 98", "USD": "+1 206", "EUR": "+49 221", "GBP": "+44 118"}
BAND_COLORS = [(31, 78, 121), (22, 101, 82), (88, 44, 131), (153, 51, 51), (40, 40, 60)]

# ---------------------------------------------------------------- helpers


def q2(d: Decimal) -> Decimal:
    return d.quantize(TWO, rounding=ROUND_HALF_UP)


def fmt_money(d: Decimal, currency: str) -> str:
    """Indian grouping (1,18,000.00) for INR, western (118,000.00) otherwise."""
    d = q2(d)
    if currency != "INR":
        return f"{d:,.2f}"
    sign = "-" if d < 0 else ""
    whole, frac = f"{abs(d):.2f}".split(".")
    if len(whole) > 3:
        head, tail = whole[:-3], whole[-3:]
        groups = []
        while len(head) > 2:
            groups.insert(0, head[-2:])
            head = head[:-2]
        if head:
            groups.insert(0, head)
        whole = ",".join(groups + [tail])
    return f"{sign}{whole}.{frac}"


def fmt_qty(q: Decimal) -> str:
    return format(q.normalize(), "f")


def fmt_date(d: date, style: int) -> str:
    if style == 0:
        return f"{d.day:02d}/{d.month:02d}/{d.year}"
    if style == 1:
        return f"{d.day:02d}-{MONTHS[d.month - 1][:3]}-{d.year}"
    if style == 2:
        return f"{MONTHS[d.month - 1]} {d.day}, {d.year}"
    return d.isoformat()


def make_gstin(rng: random.Random, state: str, name: str) -> str:
    pan = ("".join(rng.choice(LETTERS) for _ in range(3)) + rng.choice("CFP")
           + (name[0].upper() if name[0].isalpha() else "X")
           + f"{rng.randint(0, 9999):04d}" + rng.choice(LETTERS))
    return f"{state}{pan}{rng.choice('123')}Z{rng.choice(ALNUM)}"


def money_json(d: Decimal | None) -> float | None:
    return None if d is None else float(q2(d))


# ---------------------------------------------------------------- planning


@dataclass
class Line:
    description: str
    quantity: Decimal
    unit_price: Decimal
    amount: Decimal  # as printed


@dataclass
class InvoiceSpec:
    n: int
    kind: str
    layout: str
    currency: str
    vendor_name: str
    vendor_address: list[str]
    vendor_gstin: str | None  # as printed
    buyer: tuple[str, str, str | None] | None  # name, address, gstin
    invoice_number: str
    invoice_date: date
    date_style: int
    lines: list[Line]
    subtotal: Decimal  # as printed
    tax_lines: list[tuple[str, Decimal]]
    tax_total: Decimal | None
    total: Decimal  # as printed
    phone: str
    error: str | None = None
    note: str = ""
    effects: list[str] = field(default_factory=list)

    @property
    def id(self) -> str:
        return f"inv_{self.n:03d}"

    @property
    def gst(self) -> bool:
        return self.kind.startswith("gst")


def _kinds(rng: random.Random, count: int) -> list[str]:
    base = (["gst_intra"] * 10 + ["gst_inter"] * 4 + ["inr_plain"] * 2 + ["usd"] * 2
            + ["eur", "gbp"])
    kinds = base + [rng.choice(base) for _ in range(max(0, count - BASE_COUNT))]
    rng.shuffle(kinds)
    for n in GST_REQUIRED_IDS:
        pos = n - 1
        if pos < len(kinds) and not kinds[pos].startswith("gst"):
            j = next(i for i, k in enumerate(kinds)
                     if k.startswith("gst") and (i + 1) not in ERRORS)
            kinds[pos], kinds[j] = kinds[j], kinds[pos]
    return kinds


def _quantity(rng: random.Random) -> Decimal:
    return Decimal("2.5") if rng.random() < 0.12 else Decimal(rng.randint(1, 12))


def _price(rng: random.Random, lo: int, hi: int) -> Decimal:
    if rng.random() < 0.5:
        return Decimal(rng.randint(lo, hi))
    return Decimal(rng.randint(lo * 100, hi * 100)) / 100


def _invoice_number(rng: random.Random, name: str, d: date) -> str:
    initials = "".join(w[0] for w in name.split() if w[0].isalpha())[:3].upper()
    n = rng.randint(1, 9999)
    fy = d.year if d.month >= 4 else d.year - 1
    style = rng.randrange(4)
    if style == 0:
        return f"{initials}/{d.year}/{n:04d}"
    if style == 1:
        return f"INV-{n:05d}"
    if style == 2:
        return f"{fy % 100:02d}-{(fy + 1) % 100:02d}/{n:03d}"
    return f"{initials}-INV-{n}"


def plan_invoices(seed: int, count: int) -> list[InvoiceSpec]:
    rng = random.Random(seed)
    total = max(count, BASE_COUNT)
    kinds = _kinds(rng, total)
    layouts = (["classic", "modern", "receipt"] * math.ceil(total / 3))[:total]
    rng.shuffle(layouts)
    ids = list(range(1, total + 1))
    picked = rng.sample(ids, 9)
    effects = {n: [] for n in ids}
    for n in picked[:4]:
        effects[n].append("rotate")
    for n in picked[4:7]:
        effects[n].append("blur")
    for n in picked[7:9]:
        effects[n].append("noise")

    start, end = date(2025, 1, 1), date(2026, 11, 30)
    specs = []
    for n, kind, layout in zip(ids, kinds, layouts, strict=True):
        d = start + timedelta(days=rng.randrange((end - start).days + 1))
        buyer = None
        tax_label, rate = None, 0
        if kind.startswith("gst"):
            name, city, state, street = rng.choice(IN_VENDORS)
            currency = "INR"
            address = [street, f"{city} - {rng.randint(110001, 699999)}"]
            gstin = make_gstin(rng, state, name)
            rate = rng.choice([5, 12, 18])
            if rng.random() < 0.5:
                bname, baddr, bstate = rng.choice(BUYERS)
                if kind == "gst_intra":
                    bstate = state
                elif bstate == state:
                    bstate = "06" if state != "06" else "29"
                buyer = (bname, baddr, make_gstin(rng, bstate, bname))
            else:
                bname, baddr, _ = rng.choice(BUYERS)
                buyer = (bname, baddr, None)
            pool = IN_ITEMS
            date_styles = [0, 1, 2, 3]
        elif kind == "inr_plain":
            name, city, street = rng.choice(IN_SMALL_VENDORS)
            currency, gstin = "INR", None
            address = [street, city]
            pool = IN_SMALL_ITEMS
            date_styles = [0, 1, 2, 3]
        else:
            currency = kind.upper()
            name, a1, a2, tax_label, rate = rng.choice(INTL_VENDORS[currency])
            gstin = None
            address = [a1, a2]
            pool = INTL_ITEMS
            date_styles = [1, 2, 3]  # no ambiguous dd/mm for international vendors
            if rng.random() < 0.5:
                buyer = ("Acme Industries Pvt Ltd", "Andheri East, Mumbai, India", None)

        while True:
            items = rng.sample(pool, rng.randint(1, min(6, len(pool))))
            lines = []
            for desc, lo, hi in items:
                q = _quantity(rng)
                if desc.startswith("Xerox"):
                    q = Decimal(rng.randint(40, 300))
                p = _price(rng, lo, hi)
                lines.append(Line(desc, q, p, q2(q * p)))
            subtotal = sum((li.amount for li in lines), Decimal(0))
            if subtotal >= 300:
                break

        error, note = ERRORS.get(n, (None, ""))
        if error == "line_amount_mismatch":
            i = rng.randrange(len(lines))
            lines[i].amount += 100
            subtotal = sum((li.amount for li in lines), Decimal(0))
        if error == "subtotal_mismatch":
            subtotal -= 250

        tax_lines: list[tuple[str, Decimal]] = []
        if kind == "gst_intra":
            half = q2(subtotal * rate / 200)
            tax_lines = [(f"CGST @ {rate / 2:g}%", half), (f"SGST @ {rate / 2:g}%", half)]
        elif kind == "gst_inter":
            tax_lines = [(f"IGST @ {rate}%", q2(subtotal * rate / 100))]
        elif tax_label:
            tax_lines = [(f"{tax_label} @ {rate}%", q2(subtotal * rate / 100))]
        tax_total = sum((t for _, t in tax_lines), Decimal(0)) if tax_lines else None
        total = subtotal + (tax_total or 0)

        if error == "total_mismatch" and n == 4:
            total += 500
        if error == "total_mismatch" and n == 19:
            total = subtotal
        if error == "invalid_gstin":
            gstin = gstin[:13] + "Y" + gstin[14:]

        specs.append(InvoiceSpec(
            n=n, kind=kind, layout=layout, currency=currency, vendor_name=name,
            vendor_address=address, vendor_gstin=gstin, buyer=buyer,
            invoice_number=_invoice_number(rng, name, d), invoice_date=d,
            date_style=rng.choice(date_styles), lines=lines, subtotal=subtotal,
            tax_lines=tax_lines, tax_total=tax_total, total=total,
            phone=f"{PHONE_PREFIX[currency]} {rng.randint(1000, 9999)} {rng.randint(1000, 9999)}",
            error=error, note=note, effects=effects[n],
        ))
    return specs[:count]


def ground_truth(s: InvoiceSpec) -> dict:
    return {
        "id": s.id,
        "file": f"{s.id}.png",
        "layout": s.layout,
        "gst": s.gst,
        "fields": {
            "vendor_name": s.vendor_name,
            "vendor_gstin": s.vendor_gstin,
            "invoice_number": s.invoice_number,
            "invoice_date": s.invoice_date.isoformat(),
            "currency": s.currency,
            "line_items": [
                {"description": li.description, "quantity": float(li.quantity),
                 "unit_price": money_json(li.unit_price), "amount": money_json(li.amount)}
                for li in s.lines
            ],
            "subtotal": money_json(s.subtotal),
            "tax_total": money_json(s.tax_total),
            "total": money_json(s.total),
        },
        "expected_status": "needs_review" if s.error else "auto_approved",
        "injected_errors": [s.error] if s.error else [],
        "notes": s.note,
    }


# ---------------------------------------------------------------- fonts

FONT_DIRS = [Path("C:/Windows/Fonts"), Path("/usr/share/fonts/truetype/dejavu"),
             Path("/System/Library/Fonts/Supplemental")]
FAMILIES = [  # (regular, bold)
    ("arial.ttf", "arialbd.ttf"), ("times.ttf", "timesbd.ttf"),
    ("calibri.ttf", "calibrib.ttf"), ("DejaVuSans.ttf", "DejaVuSans-Bold.ttf"),
    ("DejaVuSerif.ttf", "DejaVuSerif-Bold.ttf"), ("Arial.ttf", "Arial Bold.ttf"),
]
MONO = [("cour.ttf", "courbd.ttf"), ("DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf"),
        ("Courier New.ttf", "Courier New Bold.ttf")]


def _find(name: str) -> Path | None:
    for d in FONT_DIRS:
        p = d / name
        if p.is_file():
            return p
    return None


def _available(candidates):
    out = []
    for reg, bold in candidates:
        r = _find(reg)
        if r:
            out.append((r, _find(bold) or r))
    return out


class Fonts:
    def __init__(self, rng: random.Random, mono: bool):
        fams = _available(MONO if mono else FAMILIES)
        self.paths = rng.choice(fams) if fams else None
        self._cache: dict[tuple[bool, int], ImageFont.FreeTypeFont] = {}

    def get(self, size: int, bold: bool = False):
        key = (bold, size)
        if key not in self._cache:
            if self.paths:
                self._cache[key] = ImageFont.truetype(str(self.paths[1 if bold else 0]), size)
            else:
                self._cache[key] = ImageFont.load_default(size=size)
        return self._cache[key]


# ---------------------------------------------------------------- rendering

BLACK, GREY, LIGHT = (20, 20, 20), (110, 110, 110), (235, 235, 235)


class Canvas:
    def __init__(self, w: int, h: int, fonts: Fonts):
        self.img = Image.new("RGB", (w, h), "white")
        self.d = ImageDraw.Draw(self.img)
        self.f = fonts
        self.w = w

    def text(self, x, y, s, size=22, bold=False, fill=BLACK, align="left"):
        font = self.f.get(size, bold)
        if align == "right":
            x -= self.d.textlength(s, font=font)
        elif align == "center":
            x -= self.d.textlength(s, font=font) / 2
        self.d.text((x, y), s, font=font, fill=fill)


def _date_label(s: InvoiceSpec) -> str:
    return fmt_date(s.invoice_date, s.date_style)


def _m(s: InvoiceSpec, d: Decimal, prefix: bool = False) -> str:
    v = fmt_money(d, s.currency)
    return f"{CURRENCY_PREFIX[s.currency]}{v}" if prefix else v


def render_classic(s: InvoiceSpec, fonts: Fonts) -> Image.Image:
    W, H, M = 1240, 1754, 90
    c = Canvas(W, H, fonts)
    c.text(M, M, s.vendor_name, 36, bold=True)
    y = M + 52
    for line in s.vendor_address:
        c.text(M, y, line, 22, fill=GREY)
        y += 30
    if s.vendor_gstin:
        c.text(M, y, f"GSTIN: {s.vendor_gstin}", 22)
        y += 30
    c.text(M, y, f"Phone: {s.phone}", 22, fill=GREY)
    c.text(W - M, M, "TAX INVOICE" if s.gst else "INVOICE", 40, bold=True, align="right")
    c.text(W - M, M + 64, f"Invoice No: {s.invoice_number}", 24, align="right")
    c.text(W - M, M + 98, f"Date: {_date_label(s)}", 24, align="right")
    c.text(W - M, M + 132, f"Currency: {s.currency}", 22, fill=GREY, align="right")
    y = max(y + 50, 330)
    c.d.line([(M, y), (W - M, y)], fill=BLACK, width=2)
    y += 20
    if s.buyer:
        c.text(M, y, "Bill To:", 24, bold=True)
        c.text(M, y + 34, s.buyer[0], 22)
        c.text(M, y + 64, s.buyer[1], 22, fill=GREY)
        if s.buyer[2]:
            c.text(M, y + 94, f"GSTIN: {s.buyer[2]}", 22)
        y += 140
    # table
    cols = [M, M + 60, 640, 780, 960, W - M]  # #, description, |qty|, rate|, amount|
    rh = 50
    c.d.rectangle([M, y, W - M, y + rh], fill=LIGHT, outline=BLACK, width=2)
    c.text(cols[0] + 12, y + 13, "#", 22, bold=True)
    c.text(cols[1] + 12, y + 13, "Description", 22, bold=True)
    c.text(cols[3] - 12, y + 13, "Qty", 22, bold=True, align="right")
    c.text(cols[4] - 12, y + 13, "Rate", 22, bold=True, align="right")
    c.text(cols[5] - 12, y + 13, "Amount", 22, bold=True, align="right")
    top = y
    y += rh
    for i, li in enumerate(s.lines, 1):
        c.d.rectangle([M, y, W - M, y + rh], outline=BLACK, width=1)
        c.text(cols[0] + 12, y + 13, str(i), 22)
        c.text(cols[1] + 12, y + 13, li.description, 22)
        c.text(cols[3] - 12, y + 13, fmt_qty(li.quantity), 22, align="right")
        c.text(cols[4] - 12, y + 13, _m(s, li.unit_price), 22, align="right")
        c.text(cols[5] - 12, y + 13, _m(s, li.amount), 22, align="right")
        y += rh
    for x in cols[1:5]:
        c.d.line([(x, top), (x, y)], fill=BLACK, width=1)
    y += 30
    rows = [("Subtotal", _m(s, s.subtotal, True), False)]
    rows += [(label, _m(s, amt, True), False) for label, amt in s.tax_lines]
    rows.append(("Total", _m(s, s.total, True), True))
    for label, value, bold in rows:
        c.text(820, y, label, 24, bold=bold, align="right")
        c.text(W - M - 12, y, value, 24, bold=bold, align="right")
        y += 38
    c.text(M, H - 150, "Thank you for your business!", 22, fill=GREY)
    c.text(M, H - 115, "This is a computer generated invoice.", 18, fill=GREY)
    return c.img


def render_modern(s: InvoiceSpec, fonts: Fonts, color) -> Image.Image:
    W, H, M = 1240, 1754, 80
    c = Canvas(W, H, fonts)
    c.d.rectangle([0, 0, W, 230], fill=color)
    c.text(M, 60, s.vendor_name, 44, bold=True, fill="white")
    c.text(M, 125, ", ".join(s.vendor_address), 22, fill="white")
    c.text(M, 160, f"Tel {s.phone}", 20, fill="white")
    c.text(W - M, 60, "INVOICE", 48, bold=True, fill="white", align="right")
    y = 280
    if s.buyer:
        c.text(M, y, "BILLED TO", 20, bold=True, fill=color)
        c.text(M, y + 32, s.buyer[0], 24, bold=True)
        c.text(M, y + 66, s.buyer[1], 22, fill=GREY)
        if s.buyer[2]:
            c.text(M, y + 98, f"Buyer GSTIN {s.buyer[2]}", 20, fill=GREY)
    details = [("Invoice #", s.invoice_number), ("Invoice date", _date_label(s)),
               ("Currency", s.currency)]
    if s.vendor_gstin:
        details.append(("Our GSTIN", s.vendor_gstin))
    dy = y
    for label, value in details:
        c.text(760, dy, label, 20, fill=GREY)
        c.text(W - M, dy, value, 22, bold=True, align="right")
        dy += 36
    y = max(dy, y + 140) + 50
    c.text(M, y, "DESCRIPTION", 20, bold=True, fill=color)
    c.text(760, y, "QTY", 20, bold=True, fill=color, align="right")
    c.text(940, y, "UNIT PRICE", 20, bold=True, fill=color, align="right")
    c.text(W - M, y, "AMOUNT", 20, bold=True, fill=color, align="right")
    y += 40
    c.d.line([(M, y), (W - M, y)], fill=color, width=3)
    rh = 52
    for i, li in enumerate(s.lines):
        if i % 2 == 0:
            c.d.rectangle([M, y, W - M, y + rh], fill=(244, 246, 250))
        c.text(M + 10, y + 14, li.description, 22)
        c.text(760, y + 14, fmt_qty(li.quantity), 22, align="right")
        c.text(940, y + 14, _m(s, li.unit_price), 22, align="right")
        c.text(W - M - 10, y + 14, _m(s, li.amount), 22, align="right")
        y += rh
    y += 40
    rows = [("Subtotal", _m(s, s.subtotal, True))]
    rows += [(label, _m(s, amt, True)) for label, amt in s.tax_lines]
    box_h = 40 * len(rows) + 90
    c.d.rectangle([640, y, W - M, y + box_h], fill=(236, 240, 246))
    ty = y + 20
    for label, value in rows:
        c.text(670, ty, label, 22, fill=GREY)
        c.text(W - M - 25, ty, value, 22, align="right")
        ty += 40
    c.d.line([(670, ty + 4), (W - M - 25, ty + 4)], fill=GREY, width=1)
    c.text(670, ty + 18, "TOTAL DUE", 26, bold=True, fill=color)
    c.text(W - M - 25, ty + 18, _m(s, s.total, True), 26, bold=True, align="right")
    c.text(M, H - 120, "Payment due within 30 days. Thank you!", 20, fill=GREY)
    return c.img


def render_receipt(s: InvoiceSpec, fonts: Fonts) -> Image.Image:
    W, M, size = 640, 28, 22
    font = fonts.get(size)
    cw = font.getlength("M")
    cols = int((W - 2 * M) // cw)
    lh = 32
    rows: list[tuple[str, str, bool]] = []  # (text, align, bold)

    def lr(left: str, right: str, bold: bool = False):
        rows.append((left + " " * max(1, cols - len(left) - len(right)) + right, "left", bold))

    dash = "-" * cols
    rows.append((s.vendor_name, "center", True))
    for a in s.vendor_address:
        rows.append((a, "center", False))
    if s.vendor_gstin:
        rows.append((f"GSTIN: {s.vendor_gstin}", "center", False))
    rows.append((f"Ph: {s.phone}", "center", False))
    rows.append((dash, "left", False))
    title = "TAX INVOICE" if s.gst else ("CASH MEMO" if s.currency == "INR" else "INVOICE")
    rows.append((title, "center", True))
    lr("Bill No:", s.invoice_number)
    lr("Date:", _date_label(s))
    lr("Currency:", s.currency)
    if s.buyer:
        rows.append((f"To: {s.buyer[0]}", "left", False))
    rows.append((dash, "left", False))
    lr("Item", "Amount", True)
    rows.append((dash, "left", False))
    for li in s.lines:
        rows.append((li.description, "left", False))
        lr(f"  {fmt_qty(li.quantity)} x {_m(s, li.unit_price)}", _m(s, li.amount))
    rows.append((dash, "left", False))
    lr("Subtotal", _m(s, s.subtotal))
    for label, amt in s.tax_lines:
        lr(label, _m(s, amt))
    rows.append((dash, "left", False))
    lr(f"TOTAL {s.currency}", _m(s, s.total), True)
    rows.append((dash, "left", False))
    rows.append(("Thank you! Visit again", "center", False))

    H = 2 * 40 + lh * len(rows)
    c = Canvas(W, H, fonts)
    y = 40
    for text, align, bold in rows:
        if align == "center":
            c.text(W / 2, y, text, size, bold=bold, align="center")
        else:
            c.text(M, y, text, size, bold=bold)
        y += lh
    return c.img


def apply_effects(img: Image.Image, effects: list[str], rng: random.Random) -> Image.Image:
    if "rotate" in effects:
        angle = rng.uniform(0.5, 1.5) * rng.choice([-1, 1])
        img = img.rotate(angle, resample=Image.Resampling.BICUBIC, expand=False,
                         fillcolor="white")
    if "blur" in effects:
        img = img.filter(ImageFilter.GaussianBlur(0.6))
    if "noise" in effects:
        w, h = img.size
        nw, nh = max(1, w // 2), max(1, h // 2)
        noise = Image.frombytes("L", (nw, nh), rng.randbytes(nw * nh))
        noise = noise.resize((w, h), Image.Resampling.NEAREST).convert("RGB")
        img = Image.blend(img, noise, 0.07)
    return img


def render(s: InvoiceSpec, seed: int) -> Image.Image:
    rng = random.Random(f"{seed}:{s.id}:render")  # independent of content and of fonts found
    fonts = Fonts(rng, mono=s.layout == "receipt")
    if s.layout == "classic":
        img = render_classic(s, fonts)
    elif s.layout == "modern":
        img = render_modern(s, fonts, rng.choice(BAND_COLORS))
    else:
        img = render_receipt(s, fonts)
    return apply_effects(img, s.effects, rng)


# ---------------------------------------------------------------- main


def generate(seed: int, out: Path, count: int) -> list[dict]:
    out.mkdir(parents=True, exist_ok=True)
    gts = []
    for s in plan_invoices(seed, count):
        render(s, seed).save(out / f"{s.id}.png", "PNG")
        gt = ground_truth(s)
        (out / f"{s.id}.json").write_text(
            json.dumps(gt, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        gts.append(gt)
    return gts


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Generate synthetic eval invoices.")
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--count", type=int, default=BASE_COUNT)
    args = ap.parse_args(argv)
    if args.count < 1:
        ap.error("--count must be >= 1")
    gts = generate(args.seed, args.out, args.count)
    bad = [g["id"] for g in gts if g["expected_status"] == "needs_review"]
    print(f"wrote {len(gts)} invoices to {args.out} (needs_review: {', '.join(bad) or 'none'})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
