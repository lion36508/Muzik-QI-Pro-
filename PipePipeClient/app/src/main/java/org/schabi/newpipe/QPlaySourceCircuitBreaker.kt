package org.schabi.newpipe

import java.util.concurrent.ConcurrentHashMap

/**
 * Per-source circuit breaker for the Global Hub feed.
 * One broken/slow platform must never block All Mix or other sources:
 * after [FAILURE_THRESHOLD] consecutive failures a source is skipped for
 * [OPEN_MS]; a single success closes it again. In-memory only, no I/O,
 * so the success path pays ~nothing.
 */
object QPlaySourceCircuitBreaker {
    private const val FAILURE_THRESHOLD = 3
    private const val OPEN_MS = 5 * 60 * 1000L

    private class State {
        var consecutiveFailures: Int = 0
        var openUntilMs: Long = 0L
    }

    private val states = ConcurrentHashMap<Int, State>()

    fun isOpen(serviceId: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val state = states[serviceId] ?: return false
        synchronized(state) {
            return state.openUntilMs > nowMs
        }
    }

    fun recordSuccess(serviceId: Int) {
        val state = states[serviceId] ?: return
        synchronized(state) {
            state.consecutiveFailures = 0
            state.openUntilMs = 0L
        }
    }

    fun recordFailure(serviceId: Int, nowMs: Long = System.currentTimeMillis()) {
        val state = states.getOrPut(serviceId) { State() }
        synchronized(state) {
            state.consecutiveFailures += 1
            if (state.consecutiveFailures >= FAILURE_THRESHOLD) {
                state.openUntilMs = nowMs + OPEN_MS
                state.consecutiveFailures = 0
            }
        }
    }

    /** Sources currently skipped, for an honest small note in the UI. */
    fun openServiceIds(nowMs: Long = System.currentTimeMillis()): Set<Int> =
        states.entries.filter { (_, state) ->
            synchronized(state) { state.openUntilMs > nowMs }
        }.map { it.key }.toSet()
}
