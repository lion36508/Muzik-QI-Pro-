package org.schabi.newpipe

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Adaptive metadata/search concurrency. ExoPlayer media loads keep their existing controller. */
object QPlayNetworkRequestGate {
    /** Maximum time a request may wait for a concurrency permit before failing fast. */
    private const val GATE_TIMEOUT_MS = 30_000L

    private val mutex = Mutex()
    private val activeChanged = MutableStateFlow(0L)
    private var activeRequests = 0

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            QPlayNetworkMonitor.state.collect {
                activeChanged.update { it + 1L }
            }
        }
    }

    suspend fun <T> withPermit(block: suspend () -> T): T {
        if (!QPlayNetworkMonitor.awaitInternetCapability()) {
            throw IOException("No Internet-capable network is available. QPlay will wait for reconnection.")
        }
        // Shared with acquire(): if the gate timeout (or external cancellation) lands in the
        // same instant a permit is granted, this flag still records that we hold one, so the
        // finally block below can always give it back. Without it that race leaks a permit
        // and the gate slowly strangles itself to zero capacity.
        val permitHeld = AtomicBoolean(false)
        try {
            val acquired = withTimeoutOrNull(GATE_TIMEOUT_MS) { acquire(permitHeld) } ?: false
            if (!acquired) {
                throw IOException(
                    "Timed out waiting ${GATE_TIMEOUT_MS / 1_000}s for a network request slot."
                )
            }
            if (!QPlayNetworkMonitor.state.value.hasInternetCapability) {
                throw IOException("Internet connectivity was lost before the request started.")
            }
            return block()
        } finally {
            if (permitHeld.compareAndSet(true, false)) {
                releasePermit()
            }
        }
    }

    private suspend fun acquire(permitHeld: AtomicBoolean): Boolean {
        while (true) {
            val observedVersion = activeChanged.value
            var acquired = false
            mutex.withLock {
                val capacity = QPlayNetworkMonitor.state.value.maxConcurrentRequests
                if (capacity > 0 && activeRequests < capacity) {
                    activeRequests++
                    // Record ownership inside the lock, before any suspension point, so a
                    // cancellation delivered right after the grant cannot lose track of it.
                    permitHeld.set(true)
                    acquired = true
                }
            }
            if (acquired) return true
            activeChanged.first { it != observedVersion }
        }
    }

    /**
     * Releases a permit even when the calling coroutine has been cancelled. A plain
     * [Mutex.withLock] in a finally block is itself cancellable while waiting for the lock,
     * which would throw CancellationException and leak the permit permanently.
     */
    private suspend fun releasePermit() {
        withContext(NonCancellable) {
            mutex.withLock {
                activeRequests = (activeRequests - 1).coerceAtLeast(0)
                activeChanged.update { it + 1L }
            }
        }
    }
}
