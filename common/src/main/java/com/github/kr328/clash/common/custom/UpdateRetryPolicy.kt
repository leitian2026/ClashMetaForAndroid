package com.github.kr328.clash.common.custom

/**
 * CUSTOM #53: when a failed automatic subscription update is tried again. Pure logic, no Android dependency.
 * The tries back off from 2 minutes to 1 hour, and the LAST try always falls exactly one update interval after the
 * failure, which is the time the next normal update was due. So for any interval a retry is never later or more
 * frequent than the normal update it replaces, and no part of the interval is left empty after the steps run out.
 * At most [MAX_RETRIES] tries follow one failure. A profile without an automatic update (interval below 15 minutes)
 * is not retried.
 */
object UpdateRetryPolicy {
    /** The interval below which ProfileReceiver schedules no automatic update at all (15 minutes). */
    const val MIN_INTERVAL_MS = 15 * 60_000L

    /** A step is only taken when at least this much of the interval is left after it; otherwise the last try takes the rest. */
    const val MIN_DELAY_MS = 2 * 60_000L

    private val STEPS_MINUTES = longArrayOf(2, 5, 15, 30, 60)

    /** The steps plus the last try that fills the interval. */
    val MAX_RETRIES: Int = STEPS_MINUTES.size + 1

    /** Delay before try number [attempt] (1 = the first retry); null when none is left or the profile is not updated automatically. */
    fun delayMs(attempt: Int, intervalMs: Long): Long? {
        if (intervalMs < MIN_INTERVAL_MS) return null
        if (attempt < 1 || attempt > MAX_RETRIES) return null
        var elapsed = 0L // the waits of the tries before this one
        for (index in 0 until attempt) {
            val remaining = intervalMs - elapsed
            if (remaining <= 0L) return null
            val step = STEPS_MINUTES.getOrNull(index)?.times(60_000L)
            // out of steps, or too little left after this step: this try is the last one and waits for the rest of the interval
            val delay = if (step == null || remaining - step < MIN_DELAY_MS) remaining else step
            if (index == attempt - 1) return delay
            elapsed += delay
        }
        return null
    }
}
