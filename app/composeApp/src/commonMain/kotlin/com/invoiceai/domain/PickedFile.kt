package com.invoiceai.domain

/** A file chosen by pick / drop / camera. [mimeType] is a best guess, used for the thumbnail only. */
class PickedFile(val name: String, val bytes: ByteArray, val mimeType: String) {
    val size: Long get() = bytes.size.toLong()

    override fun equals(other: Any?): Boolean =
        other is PickedFile && name == other.name && mimeType == other.mimeType && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = (name.hashCode() * 31 + mimeType.hashCode()) * 31 + bytes.contentHashCode()

    override fun toString(): String = "PickedFile(name=$name, size=${bytes.size}, mimeType=$mimeType)"

    companion object {
        /** Builds a PickedFile with mime = [mimeForFileName] ?: "application/octet-stream". */
        fun of(name: String, bytes: ByteArray): PickedFile =
            PickedFile(name, bytes, mimeForFileName(name) ?: "application/octet-stream")
    }
}

/** png→image/png, jpg/jpeg→image/jpeg, webp→image/webp, pdf→application/pdf, else null. */
fun mimeForFileName(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "pdf" -> "application/pdf"
    else -> null
}
