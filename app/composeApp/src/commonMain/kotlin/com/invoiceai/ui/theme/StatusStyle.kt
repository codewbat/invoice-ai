package com.invoiceai.ui.theme

import androidx.compose.ui.graphics.vector.ImageVector
import com.invoiceai.data.model.InvoiceStatus

/** Chip colours for a status. Unknown → neutral. */
fun InvoiceStatus.colors(ext: ExtendedColors): StatusColors = when (this) {
    InvoiceStatus.AutoApproved -> ext.autoApproved
    InvoiceStatus.NeedsReview -> ext.needsReview
    InvoiceStatus.Approved -> ext.approved
    InvoiceStatus.Unknown -> ext.neutral
}

fun InvoiceStatus.label(): String = when (this) {
    InvoiceStatus.AutoApproved -> "Auto-approved"
    InvoiceStatus.NeedsReview -> "Needs review"
    InvoiceStatus.Approved -> "Approved"
    InvoiceStatus.Unknown -> "Unknown"
}

/** Short label for filter chips / count cards ("Auto", "Review", "Approved"). */
fun InvoiceStatus.shortLabel(): String = when (this) {
    InvoiceStatus.AutoApproved -> "Auto"
    InvoiceStatus.NeedsReview -> "Review"
    InvoiceStatus.Approved -> "Approved"
    InvoiceStatus.Unknown -> "Unknown"
}

fun InvoiceStatus.icon(): ImageVector = when (this) {
    InvoiceStatus.AutoApproved -> AppIcons.AutoAwesome
    InvoiceStatus.NeedsReview -> AppIcons.Warning
    InvoiceStatus.Approved -> AppIcons.CheckCircle
    InvoiceStatus.Unknown -> AppIcons.Description
}
