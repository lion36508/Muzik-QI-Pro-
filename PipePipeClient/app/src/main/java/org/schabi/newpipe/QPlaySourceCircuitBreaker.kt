package org.schabi.newpipe

import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-source circuit breaker for the Global Hub feed.
 * One broken/slow platform must never block All Mix or other sources:
 * after [FAILURE_THRESHOLD] consecutive real provider failures a source
 * is skipped with a short escalating cooldown (45s -> 90s -> 180s max);
 * a single success or manual retry closes it again.
 */
object QPlaySourceCircuitBreaker {
    private const val FAILURE_THRESHOLD = 3
    private const val BASE_OPEN_MS = 45_000L
    private const val MAX_OPEN_MS = 180_000L

    private class State {
        var consecutiveFailures: Int = 0
        var trips: Int = 0
        var openUntilMs: Long = 0L
    }

    private val states = ConcurrentHashMap<Int, State>()

    fun isOpen(serviceId: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val state = states[serviceId] ?: return false
        synchronized(state) {
            return state.openUntilMs > nowMs
        }
    }

    /** True only for real provider/network errors; never trip on local cancellation or gate busy. */
    fun shouldRecordFailure(failure: Throwable?): Boolean {
        if (failure == null) return false
        if (failure is CancellationException || failure is QPlayGateBusyException) return false
        val msg = failure.message?.lowercase().orEmpty()
        if (msg.contains("no internet-capable network") ||
            msg.contains("network is busy right now") ||
            msg.contains("waiting for a network request slot")
        ) {
            return false
        }
        return true
    }

    fun recordSuccess(serviceId: Int) {
        val state = states[serviceId] ?: return
        synchronized(state) {
            state.consecutiveFailures = 0
            state.trips = 0
            state.openUntilMs = 0L
        }
    }

    fun recordFailure(
        serviceId: Int,
        nowMs: Long = System.currentTimeMillis(),
        failure: Throwable? = null
    ) {
        if (failure != null && !shouldRecordFailure(failure)) return
        val state = states.getOrPut(serviceId) { State() }
        synchronized(state) {
            state.consecutiveFailures += 1
            if (state.consecutiveFailures >= FAILURE_THRESHOLD) {
                val factor = 1L shl state.trips.coerceAtMost(2)
                val cooldownMs = (BASE_OPEN_MS * factor).coerceAtMost(MAX_OPEN_MS)
                state.openUntilMs = nowMs + cooldownMs
                state.consecutiveFailures = 0
                state.trips = (state.trips + 1).coerceAtMost(2)
            }
        }
    }

    fun reset(serviceId: Int) {
        val state = states[serviceId] ?: return
        synchronized(state) {
            state.consecutiveFailures = 0
            state.trips = 0
            state.openUntilMs = 0L
        }
    }

    fun resetAll() {
        states.values.forEach { state ->
            synchronized(state) {
                state.consecutiveFailures = 0
                state.trips = 0
                state.openUntilMs = 0L
            }
        }
    }

    /** Sources currently skipped, for an honest small note in the UI. */
    fun openServiceIds(nowMs: Long = System.currentTimeMillis()): Set<Int> =
        states.entries.filter { (_, state) ->
            synchronized(state) { state.openUntilMs > nowMs }
        }.map { it.key }.toSet()
}
