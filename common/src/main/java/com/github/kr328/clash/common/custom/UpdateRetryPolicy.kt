package com.github.kr328.clash.common.custom

/**
 * CUSTOM #53: when a failed automatic subscription update is tried again. Pure logic, no Android dependency.
 * Retries are bounded (at most [MAX_RETRIES]); they back off from 2 minutes to 1 hour and never wait longer than the
 * profile's own update interval. A profile without an automatic update (interval below 15 minutes) is not retried.
 */
object UpdateRetryPolicy {
    /** The interval below which ProfileReceiver schedules no automatic update at all (15 minutes). */
    const val MIN_INTERVAL_MS = 15 * 60_000L

    private val STEPS_MINUTES = longArrayOf(2, 5, 15, 30, 60)

    val MAX_RETRIES: Int = STEPS_MINUTES.size

    /** Delay before retry number [attempt] (1 = the first retry); null when no retry is left or the profile is not updated automatically. */
    fun delayMs(attempt: Int, intervalMs: Long): Long? {
        if (intervalMs < MIN_INTERVAL_MS) return null
        if (attempt < 1 || attempt > MAX_RETRIES) return null
        return minOf(STEPS_MINUTES[attempt - 1] * 60_000L, intervalMs)
    }
}
