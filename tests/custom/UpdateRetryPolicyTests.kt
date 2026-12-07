package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.UpdateRetryPolicy

object UpdateRetryPolicyTests { // #53
    private const val MINUTE = 60_000L

    private fun delays(intervalMinutes: Long): List<Long?> =
        (1..UpdateRetryPolicy.MAX_RETRIES).map { UpdateRetryPolicy.delayMs(it, intervalMinutes * MINUTE)?.div(MINUTE) }

    fun run() {
        check(UpdateRetryPolicy.MAX_RETRIES == 5, "five retries at most")
        check(delays(24 * 60) == listOf(2L, 5L, 15L, 30L, 60L), "a long interval leaves the steps as they are")
        check(delays(6 * 60) == listOf(2L, 5L, 15L, 30L, 60L), "six hours still fits all five retries")
        check(delays(30) == listOf(2L, 5L, 15L, 8L, null), "30 minutes: the last wait fills the interval, then no more")
        check(delays(15) == listOf(2L, 5L, 8L, null, null), "15 minutes: three retries, the third fills the interval")
        check(delays(23) == listOf(2L, 5L, 15L, null, null), "a remainder below the minimum wait is not retried")
        check(delays(60) == listOf(2L, 5L, 15L, 30L, 8L), "one hour: the fifth wait is cut to what is left")

        for (interval in listOf(15L, 16L, 23L, 30L, 45L, 60L, 90L, 180L, 24 * 60L)) {
            val total = (1..UpdateRetryPolicy.MAX_RETRIES).mapNotNull { UpdateRetryPolicy.delayMs(it, interval * MINUTE) }.sum()
            check(total <= interval * MINUTE, "the retries of a $interval minute interval add up to no more than the interval")
        }

        val day = 24 * 60 * MINUTE
        check(UpdateRetryPolicy.delayMs(UpdateRetryPolicy.MAX_RETRIES + 1, day) == null, "no retry is left after the last step")
        check(UpdateRetryPolicy.delayMs(0, day) == null && UpdateRetryPolicy.delayMs(-1, day) == null, "retry numbers start at one")
        val quarter = UpdateRetryPolicy.MIN_INTERVAL_MS
        check(UpdateRetryPolicy.delayMs(1, quarter - 1) == null && UpdateRetryPolicy.delayMs(1, 0) == null, "a profile without an automatic update is not retried")
    }
}
