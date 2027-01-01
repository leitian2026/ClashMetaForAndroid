package com.github.kr328.clash.design.custom

// CUSTOM (CUSTOM.md #21): the core reports a never tested node like a timed out one, so the errors page only lists
// a timeout that has a record. Power: a pass over the node's own addresses, only when the page refreshes.
object TimeoutRecord {
    /** Neither the core nor a per-IP test has a record of the node. */
    const val UNTESTED = 0L

    /** No core record and an address answered the per-IP test. */
    const val PASSED = -1L

    /**
     * When the timed out test ran (unix milliseconds), else [UNTESTED] or [PASSED].
     * [coreAt] is the core's timed out test, 0 = none; [ips] is delay to time, delay 0 = failed, time 0 = not tested.
     */
    fun of(coreAt: Long, ips: List<Pair<Int, Long>>): Long {
        val tested = ips.filter { it.second > 0 }
        if (coreAt <= 0 && tested.any { it.first > 0 }) return PASSED
        return maxOf(coreAt, tested.filter { it.first <= 0 }.maxOfOrNull { it.second } ?: 0L, UNTESTED)
    }
}
