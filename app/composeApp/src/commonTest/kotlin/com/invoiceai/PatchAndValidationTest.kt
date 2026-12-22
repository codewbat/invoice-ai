package com.invoiceai

import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.LineItem
import com.invoiceai.domain.ClientChecks
import com.invoiceai.domain.PatchBuilder
import com.invoiceai.domain.UiError
import com.invoiceai.domain.todayUtcIso
import com.invoiceai.ui.preview.SampleData
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatchAndValidationTest {
    private val base = SampleData.blueOcean.fields

    @Test fun noChangesGivesNull() {
        assertNull(PatchBuilder.build(base, base))
        assertNull(PatchBuilder.build(base, base.copy(vendorName = "  Blue Ocean Supplies ")))
    }

    @Test fun onlyChangedKeysAndEmptyStringClears() {
        val p = PatchBuilder.build(base, base.copy(vendorGstin = "", total = 2360.0))!!["fields"]!!.jsonObject
        assertEquals(setOf("vendor_gstin", "total"), p.keys)
        assertEquals(JsonNull, p["vendor_gstin"])
        assertEquals("""{"fields":{"vendor_gstin":null,"total":2360.0}}""", PatchBuilder.build(base, base.copy(vendorGstin = "", total = 2360.0)).toString())
    }

    @Test fun lineItemWithNullDescriptionKeepsAllFourKeys() {
        val edited = base.copy(lineItems = base.lineItems + LineItem(null, 1.0, 50.0, 50.0))
        val json = PatchBuilder.build(base, edited)!!.toString()
        assertTrue(json.contains("\"description\":null"), json)
        assertTrue(json.contains("\"unit_price\":50.0"), json)
    }

    @Test fun emptiedLineItemsEncodeAsEmptyArray() {
        val p = PatchBuilder.build(base, base.copy(lineItems = emptyList()))!!["fields"]!!.jsonObject
        assertEquals(JsonArray(emptyList()), p["line_items"])
        assertTrue(PatchBuilder.build(base, base.copy(lineItems = emptyList())).toString().contains("\"line_items\":[]"))
    }

    @Test fun hintsMirrorBackendRules() {
        val issues = ClientChecks.hints(base, todayIso = "2026-12-22")
        assertEquals(listOf("total_mismatch"), issues.map { it.code })
        assertEquals("subtotal (2000.00) + tax_total (360.00) = 2360.00, but total is 2630.00", issues[0].message)

        val fixed = ClientChecks.hints(base.copy(total = 2360.0), todayIso = "2026-12-22")
        assertTrue(fixed.isEmpty(), fixed.toString())

        // tolerance boundary: diff 1.00 passes, 1.01 fails
        assertTrue(ClientChecks.hints(base.copy(total = 2361.0), "2026-12-22").isEmpty())
        assertEquals(listOf("total_mismatch"), ClientChecks.hints(base.copy(total = 2361.01), "2026-12-22").map { it.code })

        val bad = InvoiceFields(
            vendorGstin = "BAD", invoiceDate = "2027-01-05", currency = "inr",
            lineItems = listOf(LineItem("x", 2.0, 10.0, 25.0), LineItem("y", 1.0, 1.0, null)),
        )
        val codes = ClientChecks.hints(bad, "2026-12-22").map { it.field to it.code }
        assertTrue(("vendor_name" to "missing_field") in codes)
        assertTrue(("total" to "missing_field") in codes)
        assertTrue(("line_items[1].amount" to "missing_field") in codes)
        assertTrue(("line_items[0].amount" to "line_amount_mismatch") in codes)
        assertTrue(("vendor_gstin" to "invalid_gstin") in codes)
        assertTrue(("invoice_date" to "future_date") in codes)
        assertTrue(("currency" to "invalid_currency") in codes)
        assertEquals(listOf("invalid_date"), ClientChecks.hints(base.copy(invoiceDate = "2026-02-30", total = 2360.0), "2026-12-22").map { it.code })
    }

    @Test fun uploadSizeCheck() {
        assertNull(ClientChecks.checkUpload(10_485_760))
        assertEquals("file_too_large", ClientChecks.checkUpload(10_485_761)?.code)
        assertEquals(UiError.Kind.Client, ClientChecks.checkUpload(10_485_761)?.kind)
    }

    @Test fun todayIsComputedInUtc() {
        assertEquals("1970-01-01", todayUtcIso(0))
        assertEquals("2026-12-22", todayUtcIso(1_797_897_600_000L)) // 2026-12-22T00:00:00Z
        assertEquals("2024-02-29", todayUtcIso(1_709_164_800_000L)) // 2024-02-29T00:00:00Z
    }
}
