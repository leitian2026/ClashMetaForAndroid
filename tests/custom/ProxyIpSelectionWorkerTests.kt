package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpSelectionWorker
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

object ProxyIpSelectionWorkerTests { // #180: one worker thread, a newer event of a group drops the queued older one
    private fun waitUntil(limitMs: Long, done: () -> Boolean): Boolean {
        val end = System.nanoTime() + limitMs * 1_000_000L
        while (System.nanoTime() < end) {
            if (done()) return true
            Thread.sleep(5)
        }
        return done()
    }

    fun run() {
        val worker = ProxyIpSelectionWorker(delayMs = 120L)
        val ran = CopyOnWriteArrayList<String>()

        worker.submit("g") { ran += "g1" }
        worker.submit("g") { ran += "g2" }
        worker.submit("g") { ran += "g3" }
        check(worker.inFlight.get() == 1, "a newer event of the same group replaces the queued older ones")
        check(waitUntil(5_000) { worker.inFlight.get() == 0 }, "the queue drains")
        check(ran.toList() == listOf("g3"), "only the newest event of a group runs")

        ran.clear()
        worker.submit("a") { ran += "a" }
        worker.submit("b") { ran += "b" }
        check(worker.inFlight.get() == 2, "events of different groups are both kept")
        check(waitUntil(5_000) { worker.inFlight.get() == 0 }, "both finish")
        check(ran.toList() == listOf("a", "b"), "different groups run one after the other in order")

        ran.clear()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        worker.submit("g") { started.countDown(); release.await(5, TimeUnit.SECONDS); ran += "first" }
        check(started.await(5, TimeUnit.SECONDS), "the first event started after its wait")
        worker.submit("g") { ran += "second" }
        check(worker.inFlight.get() == 2, "a running event is not cancelled; the newer one waits behind it")
        release.countDown()
        check(waitUntil(5_000) { worker.inFlight.get() == 0 }, "both finish after the running one is released")
        check(ran.toList() == listOf("first", "second"), "the running event completes, then the newer one runs")

        ran.clear()
        worker.submit("x") { throw IllegalStateException("task failed") }
        check(waitUntil(5_000) { worker.inFlight.get() == 0 }, "a task that throws still leaves the count right")
        worker.submit("x") { ran += "after" }
        check(waitUntil(5_000) { ran.toList() == listOf("after") }, "the worker keeps working after a failed task")
    }
}
