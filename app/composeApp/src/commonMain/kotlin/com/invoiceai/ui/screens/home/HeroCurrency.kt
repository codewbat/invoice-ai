package com.invoiceai.ui.screens.home

import com.invoiceai.data.model.CurrencyTotal
import com.invoiceai.data.model.Stats

/**
 * Picks the hero currency on the dashboard:
 * INR if present; otherwise the currency with the most invoices (tie -> larger total).
 * Raw totals are never compared across currencies to choose INR vs others.
 */
fun heroCurrency(totals: List<CurrencyTotal>): CurrencyTotal? =
    totals.firstOrNull { it.currency.equals("INR", ignoreCase = true) }
        ?: totals.sortedWith(compareByDescending<CurrencyTotal> { it.invoiceCount }.thenByDescending { it.total }).firstOrNull()

/**
 * [totals] reordered so the hero currency comes first; the rest keep their original order
 * (they render as the hero's secondary "+ CODE amount (n)" line).
 */
fun orderTotalsForHero(totals: List<CurrencyTotal>): List<CurrencyTotal> {
    val hero = heroCurrency(totals) ?: return totals
    return listOf(hero) + totals.filterNot { it === hero }
}

/** [stats] with totals_by_currency ordered for the hero card. */
fun Stats.forHero(): Stats = copy(totalsByCurrency = orderTotalsForHero(totalsByCurrency))
