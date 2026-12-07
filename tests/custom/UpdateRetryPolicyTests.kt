package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.UpdateRetryPolicy

object UpdateRetryPolicyTests { // #53
    private const val MINUTE = 60_000L

    private fun delays(intervalMinutes: Long): List<Long?> =
        (1..UpdateRetryPolicy.MAX_RETRIES).map { UpdateRetryPolicy.delayMs(it, intervalMinutes * MINUTE)?.div(MINUTE) }

    fun run() {
        check(UpdateRetryPolicy.MAX_RETRIES == 6, "five steps plus the last try")
        check(delays(24 * 60) == listOf(2L, 5L, 15L, 30L, 60L, 1328L), "a day: the last try waits for the rest of the interval")
        check(delays(6 * 60) == listOf(2L, 5L, 15L, 30L, 60L, 248L), "six hours")
        check(delays(5 * 60) == listOf(2L, 5L, 15L, 30L, 60L, 188L), "five hours: no empty stretch after the steps")
        check(delays(60) == listOf(2L, 5L, 15L, 30L, 8L, null), "one hour: the fifth wait is cut to what is left")
        check(delays(30) == listOf(2L, 5L, 15L, 8L, null, null), "30 minutes: the last try fills the interval, then no more")
        check(delays(15) == listOf(2L, 5L, 8L, null, null, null), "15 minutes: three tries, the third fills the interval")
        check(delays(23) == listOf(2L, 5L, 16L, null, null, null), "a remainder below the minimum wait joins the last try")
        check(delays(113) == listOf(2L, 5L, 15L, 30L, 61L, null), "113 minutes: a step that would leave one minute takes it")
        check(delays(114) == listOf(2L, 5L, 15L, 30L, 60L, 2L), "114 minutes: a step that leaves two minutes keeps them for the last try")

        for (interval in listOf(15L, 16L, 23L, 30L, 37L, 45L, 60L, 90L, 113L, 114L, 180L, 300L, 24 * 60L, 7 * 24 * 60L)) {
            val all = (1..UpdateRetryPolicy.MAX_RETRIES).mapNotNull { UpdateRetryPolicy.delayMs(it, interval * MINUTE) }
            check(all.sum() == interval * MINUTE, "the tries of a $interval minute interval end exactly at the interval")
            check(all.all { it >= UpdateRetryPolicy.MIN_DELAY_MS }, "no try of a $interval minute interval waits less than the minimum")
        }

        val day = 24 * 60 * MINUTE
        check(UpdateRetryPolicy.delayMs(UpdateRetryPolicy.MAX_RETRIES + 1, day) == null, "no try is left after the last one")
        check(UpdateRetryPolicy.delayMs(0, day) == null && UpdateRetryPolicy.delayMs(-1, day) == null, "try numbers start at one")
        val quarter = UpdateRetryPolicy.MIN_INTERVAL_MS
        check(UpdateRetryPolicy.delayMs(1, quarter - 1) == null && UpdateRetryPolicy.delayMs(1, 0) == null, "a profile without an automatic update is not retried")
    }
}
