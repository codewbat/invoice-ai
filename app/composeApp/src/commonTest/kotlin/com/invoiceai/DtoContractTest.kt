package com.invoiceai

import com.invoiceai.data.api.AppJson
import com.invoiceai.data.model.ErrorEnvelope
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.IssueCode
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.PatchBuilder
import com.invoiceai.ui.preview.SampleData
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DtoContractTest {

    private fun parse(s: String): JsonElement = AppJson.parseToJsonElement(s)

    @Test
    fun decodesInvoiceAutoApproved() {
        val inv = AppJson.decodeFromString(Invoice.serializer(), ContractExamples.invoiceAutoApproved)
        assertEquals(InvoiceStatus.AutoApproved, inv.status)
        assertNull(inv.approvedAt)
        assertEquals("Sharma Traders Pvt Ltd", inv.fields.vendorName)
        assertEquals(2, inv.fields.lineItems.size)
        assertEquals(10.0, inv.fields.lineItems[0].quantity)
        assertEquals(8850.0, inv.fields.total)
        assertEquals(42L, inv.latencyMs)
        assertTrue(inv.issues.isEmpty())
        assertEquals(SampleData.sharmaTraders, inv)
    }

    @Test
    fun decodesInvoiceNeedsReview() {
        val inv = AppJson.decodeFromString(Invoice.serializer(), ContractExamples.invoiceNeedsReview)
        assertEquals(InvoiceStatus.NeedsReview, inv.status)
        assertEquals(2, inv.issues.size)
        assertEquals("total", inv.issues[0].field)
        assertEquals(IssueCode.TotalMismatch, IssueCode.from(inv.issues[0].code))
        assertEquals(IssueCode.LowConfidence, IssueCode.from(inv.issues[1].code))
        assertEquals(0.55, inv.fieldConfidence["vendor_gstin"])
        assertEquals(SampleData.blueOcean, inv)
    }

    @Test
    fun decodesInvoiceList() {
        val list = AppJson.decodeFromString(ListSerializer(Invoice.serializer()), ContractExamples.invoiceList)
        assertEquals(listOf(InvoiceStatus.NeedsReview, InvoiceStatus.AutoApproved), list.map { it.status })
        assertEquals(listOf(SampleData.blueOcean, SampleData.sharmaTraders), list)
    }

    @Test
    fun decodesStats() {
        val s = AppJson.decodeFromString(Stats.serializer(), ContractExamples.stats)
        assertEquals(12, s.invoiceCount)
        assertEquals(3, s.byStatus.needsReview)
        assertEquals("INR", s.totalsByCurrency.first().currency)
        assertEquals(184250.5, s.totalsByCurrency.first().total)
        assertEquals(2840.5, s.avgLatencyMs)
        assertEquals(0.89, s.latestEval?.lineItemF1)
        assertEquals(SampleData.stats, s)
    }

    @Test
    fun decodesStatsWithNullsWhenEmpty() {
        val s = AppJson.decodeFromString(
            Stats.serializer(),
            """{"invoice_count":0,"by_status":{"auto_approved":0,"needs_review":0,"approved":0},"totals_by_currency":[],"avg_latency_ms":null,"latest_eval":null}""",
        )
        assertEquals(SampleData.emptyStats, s)
    }

    @Test
    fun decodesErrorEnvelope() {
        val e = AppJson.decodeFromString(ErrorEnvelope.serializer(), ContractExamples.errorUnsupportedFile)
        assertEquals("unsupported_file_type", e.error.code)
        assertTrue(e.error.message.startsWith("File type text/plain"))
        assertEquals("text/plain", e.error.details!!.jsonObject["received"]!!.jsonPrimitive.content)
    }

    @Test
    fun patchRequestExampleMatchesPatchBuilderShape() {
        val example = parse(ContractExamples.patchRequest).jsonObject
        val original = SampleData.blueOcean.fields
        val patch = PatchBuilder.build(original, original.copy(total = 2360.0))!!
        val fields = patch["fields"]!!.jsonObject
        assertEquals(setOf("total"), fields.keys)
        assertEquals(example["fields"]!!.jsonObject["total"], fields["total"])
        // The example also re-sends vendor_gstin unchanged: the server accepts any subset of keys.
        assertTrue(example["fields"]!!.jsonObject.keys.containsAll(fields.keys))
    }

    @Test
    fun invoiceRoundTripKeepsEveryContractKeyIncludingNulls() {
        for (src in listOf(ContractExamples.invoiceAutoApproved, ContractExamples.invoiceNeedsReview)) {
            val inv = AppJson.decodeFromString(Invoice.serializer(), src)
            val encoded = AppJson.encodeToJsonElement(Invoice.serializer(), inv).jsonObject
            val original = parse(src).jsonObject
            assertEquals(original.keys, encoded.keys)
            assertEquals(JsonNull, encoded["approved_at"])
            assertEquals(original["fields"]!!.jsonObject.keys, encoded["fields"]!!.jsonObject.keys)
            assertEquals(inv, AppJson.decodeFromString(Invoice.serializer(), AppJson.encodeToString(Invoice.serializer(), inv)))
        }
    }

    @Test
    fun unknownStatusAndExtraKeysAreTolerated() {
        val src = ContractExamples.invoiceAutoApproved
            .replace("\"status\": \"auto_approved\"", "\"status\": \"archived\"")
            .replaceFirst("{", "{\"future_key\": 1,")
        val inv = AppJson.decodeFromString(Invoice.serializer(), src)
        assertEquals(InvoiceStatus.Unknown, inv.status)
    }

    @Test
    fun nullLineItemValuesDecode() {
        val inv = AppJson.decodeFromString(
            Invoice.serializer(),
            ContractExamples.invoiceNeedsReview.replace(
                "{\"description\": \"Desk lamp\", \"quantity\": 1, \"unit_price\": 800.0, \"amount\": 800.0}",
                "{\"description\": null, \"quantity\": null, \"unit_price\": null, \"amount\": null}",
            ),
        )
        val li = inv.fields.lineItems[1]
        assertNull(li.description); assertNull(li.quantity); assertNull(li.unitPrice); assertNull(li.amount)
    }

    @Test
    fun everyExampleIsValidJson() {
        listOf(
            ContractExamples.errorUnsupportedFile, ContractExamples.invoiceAutoApproved, ContractExamples.invoiceList,
            ContractExamples.invoiceNeedsReview, ContractExamples.patchRequest, ContractExamples.stats,
        ).forEach { parse(it) }
        assertEquals(2, parse(ContractExamples.invoiceList).jsonArray.size)
        assertTrue(parse(ContractExamples.patchRequest) is JsonObject)
    }
}
