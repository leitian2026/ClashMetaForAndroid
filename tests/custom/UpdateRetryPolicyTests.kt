package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.UpdateRetryPolicy

object UpdateRetryPolicyTests { // #53
    private const val MINUTE = 60_000L

    fun run() {
        val day = 24 * 60 * MINUTE
        val delays = (1..UpdateRetryPolicy.MAX_RETRIES).map { UpdateRetryPolicy.delayMs(it, day) }
        check(delays == listOf(2 * MINUTE, 5 * MINUTE, 15 * MINUTE, 30 * MINUTE, 60 * MINUTE), "retries back off from 2 minutes to 1 hour")
        check(UpdateRetryPolicy.MAX_RETRIES == 5, "five retries at most")
        check(UpdateRetryPolicy.delayMs(UpdateRetryPolicy.MAX_RETRIES + 1, day) == null, "no retry is left after the last step")
        check(UpdateRetryPolicy.delayMs(0, day) == null && UpdateRetryPolicy.delayMs(-1, day) == null, "retry numbers start at one")

        val quarter = UpdateRetryPolicy.MIN_INTERVAL_MS
        check((1..5).map { UpdateRetryPolicy.delayMs(it, quarter) } == listOf(2 * MINUTE, 5 * MINUTE, 15 * MINUTE, 15 * MINUTE, 15 * MINUTE), "a retry never waits longer than the update interval")
        check((1..5).map { UpdateRetryPolicy.delayMs(it, 3 * 60 * MINUTE) } == listOf(2 * MINUTE, 5 * MINUTE, 15 * MINUTE, 30 * MINUTE, 60 * MINUTE), "an interval above the steps leaves them as they are")
        check(UpdateRetryPolicy.delayMs(1, quarter - 1) == null && UpdateRetryPolicy.delayMs(1, 0) == null, "a profile without an automatic update is not retried")
    }
}
