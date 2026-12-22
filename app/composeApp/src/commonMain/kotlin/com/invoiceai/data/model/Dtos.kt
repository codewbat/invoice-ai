package com.invoiceai.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement

// DTOs mirror contract/openapi.yaml 1.1.0 one-to-one (snake_case via @SerialName).
// Nullable contract fields are `T? = null`; the app Json (AppJson) keeps explicitNulls = true.

@Serializable(with = InvoiceStatusSerializer::class)
enum class InvoiceStatus(val wire: String) {
    AutoApproved("auto_approved"),
    NeedsReview("needs_review"),
    Approved("approved"),

    /** Any value this client does not know (new enum values are MINOR contract changes). Never sent. */
    Unknown("unknown");

    companion object {
        fun from(w: String): InvoiceStatus = entries.firstOrNull { it.wire == w && it != Unknown } ?: Unknown
    }
}

object InvoiceStatusSerializer : KSerializer<InvoiceStatus> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("InvoiceStatus", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): InvoiceStatus = InvoiceStatus.from(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: InvoiceStatus) = encoder.encodeString(value.wire)
}

/** `code` is kept as a String (forward compatible); use [IssueCode.from] to switch on it. */
@Serializable
data class Issue(val field: String? = null, val code: String, val message: String)

enum class IssueCode(val wire: String) {
    MissingField("missing_field"),
    SubtotalMismatch("subtotal_mismatch"),
    TotalMismatch("total_mismatch"),
    LineAmountMismatch("line_amount_mismatch"),
    InvalidGstin("invalid_gstin"),
    InvalidDate("invalid_date"),
    FutureDate("future_date"),
    InvalidCurrency("invalid_currency"),
    LowConfidence("low_confidence"),
    ExtractionFailed("extraction_failed"),
    Unknown("");

    companion object {
        fun from(w: String): IssueCode = entries.firstOrNull { it.wire == w } ?: Unknown
    }
}

@Serializable
data class LineItem(
    val description: String? = null,
    val quantity: Double? = null,
    @SerialName("unit_price") val unitPrice: Double? = null,
    val amount: Double? = null,
)

@Serializable
data class InvoiceFields(
    @SerialName("vendor_name") val vendorName: String? = null,
    @SerialName("vendor_gstin") val vendorGstin: String? = null,
    @SerialName("invoice_number") val invoiceNumber: String? = null,
    @SerialName("invoice_date") val invoiceDate: String? = null,
    val currency: String? = null,
    @SerialName("line_items") val lineItems: List<LineItem> = emptyList(),
    val subtotal: Double? = null,
    @SerialName("tax_total") val taxTotal: Double? = null,
    val total: Double? = null,
)

@Serializable
data class Invoice(
    val id: String,
    val status: InvoiceStatus,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("approved_at") val approvedAt: String? = null,
    @SerialName("file_name") val fileName: String,
    @SerialName("mime_type") val mimeType: String,
    val fields: InvoiceFields,
    @SerialName("field_confidence") val fieldConfidence: Map<String, Double> = emptyMap(),
    val issues: List<Issue> = emptyList(),
    val model: String,
    @SerialName("latency_ms") val latencyMs: Long,
)

@Serializable
data class StatusCounts(
    @SerialName("auto_approved") val autoApproved: Int,
    @SerialName("needs_review") val needsReview: Int,
    val approved: Int,
)

@Serializable
data class CurrencyTotal(
    val currency: String,
    val total: Double,
    @SerialName("invoice_count") val invoiceCount: Int,
)

@Serializable
data class EvalSummary(
    @SerialName("run_at") val runAt: String,
    val model: String,
    @SerialName("invoice_count") val invoiceCount: Int,
    @SerialName("field_accuracy") val fieldAccuracy: Double,
    @SerialName("line_item_f1") val lineItemF1: Double,
    @SerialName("routing_accuracy") val routingAccuracy: Double,
)

@Serializable
data class Stats(
    @SerialName("invoice_count") val invoiceCount: Int,
    @SerialName("by_status") val byStatus: StatusCounts,
    @SerialName("totals_by_currency") val totalsByCurrency: List<CurrencyTotal>,
    @SerialName("avg_latency_ms") val avgLatencyMs: Double? = null,
    @SerialName("latest_eval") val latestEval: EvalSummary? = null,
)

@Serializable
data class Health(
    val status: String,
    val version: String,
    @SerialName("demo_mode") val demoMode: Boolean,
    val model: String,
)

@Serializable
data class ErrorBody(val code: String, val message: String, val details: JsonElement? = null)

@Serializable
data class ErrorEnvelope(val error: ErrorBody)
