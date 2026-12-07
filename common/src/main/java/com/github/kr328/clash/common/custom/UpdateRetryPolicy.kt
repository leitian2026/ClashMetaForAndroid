package com.github.kr328.clash.common.custom

/**
 * CUSTOM #53: when a failed automatic subscription update is tried again. Pure logic, no Android dependency.
 * Retries are bounded (at most [MAX_RETRIES]) and back off from 2 minutes to 1 hour. Their total time never exceeds the
 * profile's own update interval: the last wait is shortened to fill the interval exactly, and no retry follows once the
 * interval is used up, so a retry is never later or more frequent than the normal update it replaces. A profile without
 * an automatic update (interval below 15 minutes) is not retried.
 */
object UpdateRetryPolicy {
    /** The interval below which ProfileReceiver schedules no automatic update at all (15 minutes). */
    const val MIN_INTERVAL_MS = 15 * 60_000L

    /** A wait shorter than this is not worth an alarm: the retries stop instead. */
    const val MIN_DELAY_MS = 2 * 60_000L

    private val STEPS_MINUTES = longArrayOf(2, 5, 15, 30, 60)

    val MAX_RETRIES: Int = STEPS_MINUTES.size

    /** Delay before retry number [attempt] (1 = the first retry); null when no retry is left or the profile is not updated automatically. */
    fun delayMs(attempt: Int, intervalMs: Long): Long? {
        if (intervalMs < MIN_INTERVAL_MS) return null
        if (attempt < 1 || attempt > MAX_RETRIES) return null
        var elapsed = 0L // the waits of the retries before this one
        for (index in 0 until attempt) {
            val remaining = intervalMs - elapsed
            if (remaining < MIN_DELAY_MS) return null
            val delay = minOf(STEPS_MINUTES[index] * 60_000L, remaining)
            if (index == attempt - 1) return delay
            elapsed += delay
        }
        return null
    }
}
