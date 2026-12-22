package com.invoiceai.di

import com.invoiceai.data.model.Health
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * App-wide status: backend health (demo badge) and the needs_review count (Review badge).
 * [refresh] calls GET /health + GET /stats; call it on start, after upload/patch/approve and on Settings save.
 */
class AppStatus(
    private val repository: InvoiceRepository,
    private val scope: CoroutineScope,
) {
    private val _health = MutableStateFlow<Health?>(null)
    val health: StateFlow<Health?> = _health.asStateFlow()

    private val _needsReviewCount = MutableStateFlow(0)
    val needsReviewCount: StateFlow<Int> = _needsReviewCount.asStateFlow()

    /** True after a refresh where /health failed (backend unreachable). */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        job = scope.launch { refreshNow() }
    }

    suspend fun refreshNow() {
        val h = scope.async { repository.health() }
        val s = scope.async { repository.stats() }
        when (val r = h.await()) {
            is Outcome.Ok -> { _health.value = r.value; _offline.value = false }
            is Outcome.Err -> { _health.value = null; _offline.value = true }
        }
        (s.await() as? Outcome.Ok)?.let { _needsReviewCount.value = it.value.byStatus.needsReview }
    }
}
