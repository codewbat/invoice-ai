package com.invoiceai.ui.fe3

import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.data.model.LineItem
import com.invoiceai.domain.PatchBuilder
import com.invoiceai.ui.components.issueSummaryText
import com.invoiceai.ui.components.totalsIssueText
import com.invoiceai.ui.preview.SampleData
import com.invoiceai.ui.screens.detail.InvoiceDraft
import com.invoiceai.ui.screens.detail.ParsedNumber
import com.invoiceai.ui.screens.detail.computeEditHints
import com.invoiceai.ui.screens.detail.issueAnchor
import com.invoiceai.ui.screens.detail.moneyText
import com.invoiceai.ui.screens.detail.parseNumber
import com.invoiceai.ui.screens.detail.savedMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailLogicTest {
    private val today = "2026-12-22"

    @Test
    fun everySampleInvoice_roundTripsThroughTheDraftWithoutChanges() {
        SampleData.invoices.forEach { inv ->
            val fields = InvoiceDraft.from(inv.fields).toFields()
            assertEquals(null, PatchBuilder.build(inv.fields, fields!!), "draft of ${inv.id} must not produce a patch")
        }
    }

    @Test
    fun moneyText_isLosslessOrRaw() {
        assertEquals("1,84,250.50", moneyText(184250.5, "INR"))
        assertEquals("1,200.00", moneyText(1200.0, "USD"))
        assertEquals("1234.567", moneyText(1234.567, "INR")) // > 2 dp is kept exactly
        assertEquals("", moneyText(null, "INR"))
    }

    @Test
    fun parseNumber_rules() {
        assertEquals(ParsedNumber.Empty, parseNumber("  "))
        assertEquals(ParsedNumber.Value(2360.0), parseNumber("2,360.00"))
        assertEquals(ParsedNumber.Value(-50.0), parseNumber("-50"))
        assertEquals(ParsedNumber.Invalid, parseNumber("12a"))
        assertEquals(ParsedNumber.Invalid, parseNumber("NaN"))
    }

    @Test
    fun totalHint_toleranceBoundary_isStrictlyGreaterThanOne() {
        val base = InvoiceDraft.from(SampleData.blueOcean.fields)
        assertTrue(computeEditHints(base.copy(total = "2361.00"), today)["total"]!!.ok)    // diff 1.00 → ok
        assertFalse(computeEditHints(base.copy(total = "2361.01"), today)["total"]!!.ok)   // diff 1.01 → mismatch
        val missing = computeEditHints(base.copy(total = ""), today)["total"]!!
        assertEquals("Required", missing.text)
        assertEquals(2360.0, missing.suggestion)
    }

    @Test
    fun subtotal_and_lineHints() {
        val d = InvoiceDraft.from(SampleData.blueOcean.fields)
        val ok = computeEditHints(d, today)
        assertEquals("Σ line items = 2,000.00", ok["subtotal"]!!.text)
        assertTrue(ok["subtotal"]!!.ok)
        assertEquals("Valid GSTIN format", ok["vendor_gstin"]!!.text)
        assertNull(ok["line_items[0].amount"])

        val bad = computeEditHints(d.copy(lines = d.lines.mapIndexed { i, l -> if (i == 0) l.copy(amount = "1,100.00") else l }), today)
        val line = bad["line_items[0].amount"]!!
        assertEquals("qty × rate = 1,200.00", line.text)
        assertEquals(1200.0, line.suggestion)
        assertFalse(bad["subtotal"]!!.ok)
        assertEquals(1900.0, bad["subtotal"]!!.suggestion)
    }

    @Test
    fun gstin_date_currency_hints() {
        val d = InvoiceDraft.from(SampleData.blueOcean.fields)
        val h = computeEditHints(d.copy(vendorGstin = "29AABCB1234C1X5", invoiceDate = "2026-12-23", currency = "rs"), today)
        assertFalse(h["vendor_gstin"]!!.ok)
        assertEquals("Date is after today (2026-12-22)", h["invoice_date"]!!.text)
        assertEquals("Use a 3-letter code like INR", h["currency"]!!.text)
        assertEquals("Use yyyy-mm-dd, e.g. 2026-11-30", computeEditHints(d.copy(invoiceDate = "2026-02-30"), today)["invoice_date"]!!.text)
        assertEquals("At least one line item is required", computeEditHints(d.copy(lines = emptyList()), today)["line_items"]!!.text)
    }

    @Test
    fun totalsIssueText_matchesMockup() {
        val inv = SampleData.blueOcean
        assertEquals("2,000.00 + 360.00 = 2,360.00 ≠ 2,630.00", totalsIssueText(inv.issues[0], inv.fields))
        val fields = InvoiceFields(
            currency = "INR",
            lineItems = listOf(LineItem("a", 10.0, 1850.0, 18500.0), LineItem("b", 120.0, 95.0, 1140.0), LineItem("c", 30.0, 420.0, 12600.0)),
            subtotal = 42500.0,
        )
        assertEquals("Σ line items = ₹32,240.00", totalsIssueText(Issue("subtotal", "subtotal_mismatch", "server text"), fields))
        assertEquals("Required but missing", totalsIssueText(Issue("total", "missing_field", "server text"), fields))
        assertEquals("Server text", totalsIssueText(Issue("total", "some_new_code", "server text"), fields))
    }

    @Test
    fun issueSummary_and_anchors() {
        val inv = SampleData.blueOcean
        // Built from the code + fields (mockup wording), not the raw server message.
        assertEquals("Total: 2,000.00 + 360.00 = 2,360.00 ≠ 2,630.00", issueSummaryText(inv.issues[0], inv.fields))
        // Without fields: server message with labels instead of contract keys and grouped numbers.
        assertEquals(
            "Total: Subtotal (2,981.64) + tax (149.08) = 3,130.72, but total is 3,630.72",
            issueSummaryText(Issue("total", "total_mismatch", "subtotal (2981.64) + tax_total (149.08) = 3130.72, but total is 3630.72")),
        )
        assertEquals(
            "GSTIN confidence 0.55 (threshold 0.70)",
            issueSummaryText(Issue("vendor_gstin", "low_confidence", "Model confidence for vendor_gstin is 0.55 (threshold 0.70)")),
        )
        val lineFields = InvoiceFields(currency = "INR", lineItems = listOf(LineItem("a", 1.0, 1.0, 1.0), LineItem("b", 120.0, 95.0, 1140.0)))
        assertEquals(
            "Line 2 amount: 120 × 95.00 = 11,400.00, but amount is 1,140.00",
            issueSummaryText(Issue("line_items[1].amount", "line_amount_mismatch", "server"), lineFields),
        )
        assertEquals("Tax (VAT)", com.invoiceai.domain.format.taxLabel("GBP"))
        assertEquals("Tax (GST)", com.invoiceai.domain.format.taxLabel("INR"))
        assertEquals("Tax", com.invoiceai.domain.format.taxLabel("USD"))
        assertEquals("Line 2: x", issueSummaryText(Issue("line_items[1].amount", "line_amount_mismatch", "Line 2: x")))
        assertEquals("No text", issueSummaryText(Issue(null, "extraction_failed", "No text")))
        assertEquals("line_items", issueAnchor("line_items[1].amount"))
        assertEquals("totals", issueAnchor("total"))
        assertEquals("vendor_gstin", issueAnchor("vendor_gstin"))
        assertNull(issueAnchor(null))
    }

    @Test
    fun savedMessages() {
        assertEquals("Saved · 0 issues", savedMessage(0))
        assertEquals("Saved · 1 issue left", savedMessage(1))
        assertEquals("Saved · 2 issues left", savedMessage(2))
    }
}
