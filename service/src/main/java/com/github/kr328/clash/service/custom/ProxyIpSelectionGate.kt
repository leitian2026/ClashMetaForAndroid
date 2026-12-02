package com.github.kr328.clash.service.custom

import java.util.concurrent.atomic.AtomicLong

/** #180: pure decision for a proxy-selection event on an automatic hosts rule. No Android dependency. */
object ProxyIpSelectionGate {
    enum class Action {
        /** The chosen name is not a node of the target config (a group, DIRECT, ...): keep the stored node name. */
        IGNORE,

        /** Same node as already stored and nothing pending: nothing to write or run. */
        KEEP,

        /** Store the new node name and apply. */
        FOLLOW,
    }

    /** [isTargetNode] is only asked when the cheap checks cannot decide, because it needs the target config. */
    fun decide(
        storedName: String,
        pendingRerun: String,
        selectedName: String,
        isTargetNode: () -> Boolean,
    ): Action {
        if (selectedName.isBlank()) return Action.IGNORE
        if (selectedName == storedName && pendingRerun.isEmpty()) return Action.KEEP
        return if (isTargetNode()) Action.FOLLOW else Action.IGNORE
    }
}

/** #180: numbers events so that only the newest queued one still runs once it gets the apply lock. */
class ProxyIpLatestTicket {
    private val counter = AtomicLong()

    fun next(): Long = counter.incrementAndGet()

    fun isLatest(ticket: Long): Boolean = counter.get() == ticket
}
