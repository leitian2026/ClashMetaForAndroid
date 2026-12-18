package com.github.kr328.clash.design.custom

// CUSTOM (CUSTOM.md #8): text helpers of the connection detail. Pure Kotlin (no Android classes), so
// that tests/custom/ConnectionFormatTests.kt can run it on the JVM.
object ConnectionFormat {
    /** "ip:port"; an IPv6 literal gets brackets when a port follows; "" without an ip. */
    fun address(ip: String, port: String): String {
        return when {
            ip.isEmpty() -> ""
            port.isEmpty() -> ip
            ip.contains(':') -> "[$ip]:$port"
            else -> "$ip:$port"
        }
    }

    /**
     * The two largest non-zero units of [millis], e.g. "3m12s", "1h5m", "2d3h"; "" when [millis] is
     * negative (unknown start, clock moved back).
     */
    fun duration(
        millis: Long,
        day: String,
        hour: String,
        minute: String,
        second: String,
        separator: String,
    ): String {
        if (millis < 0) return ""

        val total = millis / 1000
        val d = total / 86400
        val h = total % 86400 / 3600
        val m = total % 3600 / 60
        val s = total % 60

        return when {
            d > 0 -> "$d$day$separator$h$hour"
            h > 0 -> "$h$hour$separator$m$minute"
            m > 0 -> "$m$minute$separator$s$second"
            else -> "$s$second"
        }
    }

    /** True for the catch-all rule (`MATCH`), which has no payload. */
    fun isFallbackRule(rule: String, payload: String): Boolean {
        return payload.isEmpty() && rule.equals("Match", ignoreCase = true)
    }
}
