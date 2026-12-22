package com.invoiceai.ui.preview

import com.invoiceai.data.model.CurrencyTotal
import com.invoiceai.data.model.EvalSummary
import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Issue
import com.invoiceai.data.model.LineItem
import com.invoiceai.data.model.Stats
import com.invoiceai.data.model.StatusCounts

/**
 * Sample data for @Preview and placeholders. [blueOcean] and [sharmaTraders] equal
 * contract/examples/invoice_needs_review.json and invoice_auto_approved.json; [stats] equals stats.json.
 * The other vendors are the mockup sample set (frontend-design 3). Numbers are illustrative only.
 */
object SampleData {
    private val fullConfidence = mapOf(
        "vendor_name" to 0.98, "vendor_gstin" to 0.95, "invoice_number" to 0.97, "invoice_date" to 0.96,
        "currency" to 0.99, "line_items" to 0.93, "subtotal" to 0.97, "tax_total" to 0.95, "total" to 0.98,
    )

    val blueOcean = Invoice(
        id = "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
        status = InvoiceStatus.NeedsReview,
        createdAt = "2026-12-22T09:41:03Z",
        updatedAt = "2026-12-22T09:41:03Z",
        approvedAt = null,
        fileName = "blue_ocean_supplies.jpg",
        mimeType = "image/jpeg",
        fields = InvoiceFields(
            vendorName = "Blue Ocean Supplies",
            vendorGstin = "29AABCB1234C1Z5",
            invoiceNumber = "BOS-0087",
            invoiceDate = "2026-12-01",
            currency = "INR",
            lineItems = listOf(
                LineItem("Office chair", 3.0, 400.0, 1200.0),
                LineItem("Desk lamp", 1.0, 800.0, 800.0),
            ),
            subtotal = 2000.0,
            taxTotal = 360.0,
            total = 2630.0,
        ),
        fieldConfidence = mapOf(
            "vendor_name" to 0.94, "vendor_gstin" to 0.55, "invoice_number" to 0.9, "invoice_date" to 0.92,
            "currency" to 0.99, "line_items" to 0.88, "subtotal" to 0.91, "tax_total" to 0.9, "total" to 0.86,
        ),
        issues = listOf(
            Issue("total", "total_mismatch", "subtotal (2000.00) + tax_total (360.00) = 2360.00, but total is 2630.00"),
            Issue("vendor_gstin", "low_confidence", "Model confidence for vendor_gstin is 0.55 (threshold 0.70)"),
        ),
        model = "fake",
        latencyMs = 57,
    )

    val sharmaTraders = Invoice(
        id = "3f6c1d2a-8b4e-4c7a-9f1e-2a5b6c7d8e90",
        status = InvoiceStatus.AutoApproved,
        createdAt = "2026-12-22T09:30:12Z",
        updatedAt = "2026-12-22T09:30:12Z",
        approvedAt = null,
        fileName = "sharma_traders_inv_1042.png",
        mimeType = "image/png",
        fields = InvoiceFields(
            vendorName = "Sharma Traders Pvt Ltd",
            vendorGstin = "27AAPFU0939F1ZV",
            invoiceNumber = "ST/2026/1042",
            invoiceDate = "2026-12-15",
            currency = "INR",
            lineItems = listOf(
                LineItem("A4 copier paper (ream)", 10.0, 500.0, 5000.0),
                LineItem("Toner cartridge 88A", 2.0, 1250.0, 2500.0),
            ),
            subtotal = 7500.0,
            taxTotal = 1350.0,
            total = 8850.0,
        ),
        fieldConfidence = fullConfidence,
        issues = emptyList(),
        model = "fake",
        latencyMs = 42,
    )

    val kaveri = Invoice(
        id = "5b0c9e1f-2d3a-4b5c-8d6e-7f8091a2b3c4",
        status = InvoiceStatus.AutoApproved,
        createdAt = "2026-12-21T16:05:44Z",
        updatedAt = "2026-12-21T16:05:44Z",
        fileName = "kaveri_1182.jpg",
        mimeType = "image/jpeg",
        fields = InvoiceFields(
            vendorName = "Kaveri Electricals",
            vendorGstin = "29AAGFK4821M1Z2",
            invoiceNumber = "KE/24-25/1182",
            invoiceDate = "2026-12-18",
            currency = "INR",
            lineItems = listOf(
                LineItem("LED panel 18W", 25.0, 1100.0, 27500.0),
                LineItem("MCB 32A double pole", 10.0, 1000.0, 10000.0),
                LineItem("Installation labour", 1.0, 5000.0, 5000.0),
            ),
            subtotal = 42500.0,
            taxTotal = 7650.0,
            total = 50150.0,
        ),
        fieldConfidence = fullConfidence,
        model = "fake",
        latencyMs = 61,
    )

    val annapurna = Invoice(
        id = "9c8d7e6f-5a4b-4c3d-9e2f-1a0b9c8d7e6f",
        status = InvoiceStatus.Approved,
        createdAt = "2026-12-20T11:12:00Z",
        updatedAt = "2026-12-22T10:02:00Z",
        approvedAt = "2026-12-22T10:02:00Z",
        fileName = "annapurna_dec.pdf",
        mimeType = "application/pdf",
        fields = InvoiceFields(
            vendorName = "Annapurna Caterers",
            vendorGstin = "27AAKFA7310Q1ZP",
            invoiceNumber = "AC-2291",
            invoiceDate = "2026-12-19",
            currency = "INR",
            lineItems = listOf(LineItem("Team lunch (40 pax)", 40.0, 350.0, 14000.0)),
            subtotal = 14000.0,
            taxTotal = 700.0,
            total = 14700.0,
        ),
        fieldConfidence = fullConfidence,
        model = "fake",
        latencyMs = 48,
    )

    val zenith = Invoice(
        id = "1e2d3c4b-5a69-4788-9a0b-c1d2e3f4a5b6",
        status = InvoiceStatus.AutoApproved,
        createdAt = "2026-12-19T08:20:31Z",
        updatedAt = "2026-12-19T08:20:31Z",
        fileName = "zenith_cloud_nov.pdf",
        mimeType = "application/pdf",
        fields = InvoiceFields(
            vendorName = "Zenith Cloud Services LLP",
            vendorGstin = null,
            invoiceNumber = "ZCS-INV-0412",
            invoiceDate = "2026-11-30",
            currency = "USD",
            lineItems = listOf(LineItem("Cloud hosting, November", 1.0, 1200.0, 1200.0)),
            subtotal = 1200.0,
            taxTotal = 0.0,
            total = 1200.0,
        ),
        fieldConfidence = fullConfidence,
        model = "fake",
        latencyMs = 39,
    )

    val sharmaOffice = Invoice(
        id = "7a6b5c4d-3e2f-4a1b-8c9d-0e1f2a3b4c5e",
        status = InvoiceStatus.NeedsReview,
        createdAt = "2026-12-18T14:47:09Z",
        updatedAt = "2026-12-18T14:47:09Z",
        fileName = "sharma_office_jaipur.png",
        mimeType = "image/png",
        fields = InvoiceFields(
            vendorName = "Sharma Office Supplies",
            vendorGstin = "08ABCDE1234F1Z",
            invoiceNumber = null,
            invoiceDate = "2026-12-12",
            currency = "INR",
            lineItems = listOf(
                LineItem("Ball pens (box of 50)", 4.0, 450.0, 1800.0),
                LineItem(null, 2.0, 1500.0, null),
            ),
            subtotal = 4800.0,
            taxTotal = 864.0,
            total = 5664.0,
        ),
        fieldConfidence = mapOf("vendor_name" to 0.91, "vendor_gstin" to 0.62, "invoice_date" to 0.88, "currency" to 0.99, "line_items" to 0.74, "subtotal" to 0.9, "tax_total" to 0.9, "total" to 0.93),
        issues = listOf(
            Issue("invoice_number", "missing_field", "invoice_number is required but missing"),
            Issue("line_items[1].amount", "missing_field", "Line 2: amount is required but missing"),
            Issue("vendor_gstin", "invalid_gstin", "GSTIN '08ABCDE1234F1Z' does not match the 15-character GSTIN format"),
            Issue("vendor_gstin", "low_confidence", "Model confidence for vendor_gstin is 0.62 (threshold 0.70)"),
        ),
        model = "fake",
        latencyMs = 66,
    )

    /** Newest first, like GET /invoices. */
    val invoices: List<Invoice> = listOf(blueOcean, sharmaTraders, kaveri, annapurna, zenith, sharmaOffice)

    val needsReview: List<Invoice> = invoices.filter { it.status == InvoiceStatus.NeedsReview }

    val stats = Stats(
        invoiceCount = 12,
        byStatus = StatusCounts(autoApproved = 7, needsReview = 3, approved = 2),
        totalsByCurrency = listOf(CurrencyTotal("INR", 184250.5, 11), CurrencyTotal("USD", 1200.0, 1)),
        avgLatencyMs = 2840.5,
        latestEval = EvalSummary(
            runAt = "2026-12-22T08:00:00Z", model = "gemini-flash", invoiceCount = 20,
            fieldAccuracy = 0.93, lineItemF1 = 0.89, routingAccuracy = 0.95,
        ),
    )

    val emptyStats = Stats(
        invoiceCount = 0,
        byStatus = StatusCounts(0, 0, 0),
        totalsByCurrency = emptyList(),
        avgLatencyMs = null,
        latestEval = null,
    )

    val demoHealth = Health(status = "ok", version = "1.1.0", demoMode = true, model = "fake")
    val liveHealth = Health(status = "ok", version = "1.1.0", demoMode = false, model = "gemini-flash")
}
