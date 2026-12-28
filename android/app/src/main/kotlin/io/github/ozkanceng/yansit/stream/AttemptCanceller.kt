package io.github.ozkanceng.yansit.stream

import kotlinx.coroutines.Job
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Ends a connection attempt at once: closes its sockets, stops its mDNS search and cancels its coroutine. */
internal class AttemptCanceller {
    val cancelled = AtomicBoolean(false)
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val cleanups = CopyOnWriteArrayList<() -> Unit>()
    @Volatile var job: Job? = null

    fun registerSocket(socket: Socket) {
        sockets += socket
        if (cancelled.get()) runCatching { socket.close() }
    }

    fun registerCancel(cleanup: () -> Unit) {
        cleanups += cleanup
        if (cancelled.get()) runCatching { cleanup() }
    }

    /** A part of this attempt that can also be given up alone. */
    fun child(): AttemptCanceller = AttemptCanceller().also { registerCancel(it::cancel) }

    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        job?.cancel()
        for (s in sockets) runCatching { s.close() }
        for (c in cleanups) runCatching { c() }
        sockets.clear()
        cleanups.clear()
    }

    /** `false` if cancelled meanwhile. */
    fun sleep(ms: Long): Boolean {
        val step = 50L
        var elapsed = 0L
        while (elapsed < ms) {
            if (cancelled.get()) return false
            try {
                Thread.sleep(minOf(step, ms - elapsed))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
            elapsed += step
        }
        return !cancelled.get()
    }
}
