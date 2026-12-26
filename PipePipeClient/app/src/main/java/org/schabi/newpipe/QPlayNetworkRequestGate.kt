package org.schabi.newpipe

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Adaptive metadata/search concurrency. ExoPlayer media loads keep their existing controller. */
object QPlayNetworkRequestGate {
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
        if (!QPlayNetworkMonitor.awaitValidatedInternet()) {
            throw IOException("No verified internet connection. QPlay will wait for the network.")
        }
        acquire()
        try {
            if (!QPlayNetworkMonitor.state.value.hasValidatedInternet) {
                throw IOException("Internet connectivity was lost before the request started.")
            }
            return block()
        } finally {
            mutex.withLock {
                activeRequests = (activeRequests - 1).coerceAtLeast(0)
                activeChanged.update { it + 1L }
            }
        }
    }

    private suspend fun acquire() {
        while (true) {
            val observedVersion = activeChanged.value
            var acquired = false
            mutex.withLock {
                val capacity = QPlayNetworkMonitor.state.value.maxConcurrentRequests
                if (capacity > 0 && activeRequests < capacity) {
                    activeRequests++
                    acquired = true
                }
            }
            if (acquired) return
            activeChanged.first { it != observedVersion }
        }
    }
}
