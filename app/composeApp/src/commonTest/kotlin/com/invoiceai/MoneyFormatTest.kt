package com.invoiceai

import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatInvoiceDate
import com.invoiceai.domain.format.formatLatency
import com.invoiceai.domain.format.formatMoney
import com.invoiceai.domain.format.formatPercent
import com.invoiceai.domain.format.formatQuantity
import com.invoiceai.domain.format.formatTimestamp
import com.invoiceai.domain.format.issueFieldLabel
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyFormatTest {
    @Test fun indianGrouping() {
        assertEquals("₹1,84,250.50", formatMoney(184250.5, "INR"))
        assertEquals("₹1,180.00", formatMoney(1180.0, "INR"))
        assertEquals("₹0.01", formatMoney(0.005, "INR"))
        assertEquals("-₹50.00", formatMoney(-50.0, "INR"))
        assertEquals("₹1,23,45,678.00", formatMoney(12345678.0, null))
        assertEquals("₹999.00", formatMoney(999.0, "INR"))
        assertEquals("₹0.00", formatMoney(0.0, "INR"))
    }

    @Test fun otherCurrencies() {
        assertEquals("$1,200.00", formatMoney(1200.0, "USD"))
        assertEquals("€12,345,678.90", formatMoney(12345678.9, "EUR"))
        assertEquals("£5.00", formatMoney(5.0, "GBP"))
        assertEquals("AED 1,200.00", formatMoney(1200.0, "AED"))
        assertEquals("1,200.00", formatMoney(1200.0, "UNKNOWN"))
        assertEquals("—", formatMoney(null, "INR"))
    }

    @Test fun plainAmounts() {
        assertEquals("1,200.00", formatAmountPlain(1200.0))
        assertEquals("1,84,250.50", formatAmountPlain(184250.5, "INR"))
        assertEquals("184,250.50", formatAmountPlain(184250.5, "USD"))
        assertEquals("—", formatAmountPlain(null))
    }

    @Test fun quantitiesPercentLatency() {
        assertEquals("3", formatQuantity(3.0))
        assertEquals("2.5", formatQuantity(2.5))
        assertEquals("0.125", formatQuantity(0.125))
        assertEquals("1.333", formatQuantity(1.33333))
        assertEquals("93%", formatPercent(0.934))
        assertEquals("57 ms", formatLatency(57.0))
        assertEquals("2.8 s", formatLatency(2840.5))
        assertEquals("—", formatLatency(null))
    }

    @Test fun dates() {
        assertEquals("01 Dec 2026", formatInvoiceDate("2026-12-01"))
        assertEquals("30/11/2026", formatInvoiceDate("30/11/2026"))
        assertEquals("—", formatInvoiceDate(null))
        assertEquals("22 Dec 2026, 09:41 UTC", formatTimestamp("2026-12-22T09:41:03Z"))
        assertEquals("Line 2 · Amount", issueFieldLabel("line_items[1].amount"))
        assertEquals("GSTIN", issueFieldLabel("vendor_gstin"))
    }
}
