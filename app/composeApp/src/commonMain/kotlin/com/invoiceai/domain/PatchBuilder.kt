package com.invoiceai.domain

import com.invoiceai.data.api.AppJson
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.LineItem
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Builds the PATCH body `{"fields":{...}}` containing only changed keys (contract PATCH semantics:
 * absent = unchanged, explicit null = clear). Strings are trimmed; empty → null. `line_items` is sent
 * whole when any item differs, every item with all four keys (AppJson explicitNulls); an emptied list
 * is `[]`, never null. Returns null when nothing changed.
 */
object PatchBuilder {
    fun build(original: InvoiceFields, edited: InvoiceFields): JsonObject? {
        val changes = LinkedHashMap<String, JsonElement>()

        fun str(key: String, old: String?, new: String?) {
            val n = new.clean()
            if (n != old.clean()) changes[key] = n?.let { JsonPrimitive(it) } ?: JsonNull
        }

        fun num(key: String, old: Double?, new: Double?) {
            if (new != old) changes[key] = new?.let { JsonPrimitive(it) } ?: JsonNull
        }

        str("vendor_name", original.vendorName, edited.vendorName)
        str("vendor_gstin", original.vendorGstin, edited.vendorGstin)
        str("invoice_number", original.invoiceNumber, edited.invoiceNumber)
        str("invoice_date", original.invoiceDate, edited.invoiceDate)
        str("currency", original.currency, edited.currency)

        val newItems = edited.lineItems.map { it.copy(description = it.description.clean()) }
        val oldItems = original.lineItems.map { it.copy(description = it.description.clean()) }
        if (newItems != oldItems) {
            changes["line_items"] = AppJson.encodeToJsonElement(ListSerializer(LineItem.serializer()), newItems)
        }

        num("subtotal", original.subtotal, edited.subtotal)
        num("tax_total", original.taxTotal, edited.taxTotal)
        num("total", original.total, edited.total)

        if (changes.isEmpty()) return null
        return buildJsonObject { put("fields", JsonObject(changes)) }
    }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }
}
