package com.github.kr328.clash.service.custom

import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * #180: runs node-selection events after a short wait on one worker thread (it ends 30 seconds after the last task).
 * A newer event of the same group replaces a queued older one, which is dropped without ever running, so a quick series of
 * node switches costs one thread and one run instead of one sleeping thread per switch. An event that already started is
 * never cut short. Different groups queue behind each other. No Android dependency.
 */
internal class ProxyIpSelectionWorker(private val delayMs: Long = ProxyIpSelectionGate.DEBOUNCE_MS) {
    private class Queued(val task: () -> Unit) {
        /** 0 waiting, 1 started, 2 dropped; whoever changes it from 0 owns the task. */
        val state = AtomicInteger(0)
        var future: ScheduledFuture<*>? = null
    }

    private val executor: ScheduledThreadPoolExecutor = ScheduledThreadPoolExecutor(
        1,
        ThreadFactory { runnable -> Thread(runnable, "custom-proxy-ip-selection").also { it.isDaemon = true } },
    ).also {
        it.setKeepAliveTime(30, TimeUnit.SECONDS)
        it.allowCoreThreadTimeOut(true)
        it.removeOnCancelPolicy = true
    }
    private val queued = HashMap<String, Queued>()

    /** Events waiting or running; the pre-check in the caller skips its shortcut while this is not zero. */
    val inFlight = AtomicInteger()

    @Synchronized
    fun submit(group: String, task: () -> Unit) {
        queued.remove(group)?.let { old ->
            if (old.state.compareAndSet(0, 2)) { // still waiting: drop it; a started one ends itself
                old.future?.cancel(false)
                inFlight.decrementAndGet()
            }
        }
        val item = Queued(task)
        inFlight.incrementAndGet()
        item.future = executor.schedule(
            Runnable {
                if (item.state.compareAndSet(0, 1)) {
                    try {
                        item.task()
                    } finally {
                        inFlight.decrementAndGet()
                    }
                }
            },
            delayMs, TimeUnit.MILLISECONDS,
        )
        queued[group] = item
    }
}
