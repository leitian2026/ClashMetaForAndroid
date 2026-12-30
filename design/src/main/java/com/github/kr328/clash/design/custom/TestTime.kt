package com.github.kr328.clash.design.custom

/** CUSTOM (CUSTOM.md #12): the one test time a node card shows. */
object TestTime {
    /** The later of the core's latency test and the per-IP tests (unix milliseconds), 0 = never tested. */
    fun latest(coreAt: Long, ipAt: List<Long>): Long = maxOf(coreAt, ipAt.maxOrNull() ?: 0L, 0L)
}
