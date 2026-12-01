package com.github.kr328.clash.service.custom

import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** #180: bounds a blocking call so the apply lock is never held forever; no Android dependency. */
object ProxyIpResolveGuard {
    const val TIMEOUT_MS = 30_000L

    /**
     * Runs [block] on a short-lived daemon thread. Returns its value, or null after [timeoutMs] (then [onTimeout]
     * asks the callee to stop). An exception thrown by [block] reaches the caller wrapped in an ExecutionException.
     */
    fun <T> runWithTimeout(timeoutMs: Long, onTimeout: () -> Unit, block: () -> T): T? {
        val task = FutureTask(Callable { block() })
        thread(name = "custom-proxy-ip-resolve", isDaemon = true) { task.run() }
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            runCatching(onTimeout)
            null
        }
    }
}
