package com.github.kr328.clash.service.custom

// CUSTOM (CUSTOM.md #185): which group test notices there are, so that the notification sounds only for a new one.
object GroupAlertKeys {
    private val DELAY = Regex(" [0-9]+ms$")

    /** [names], [stopped], [missed]: group names joined by ", "; a missed one ends with its delay. */
    fun of(names: String, stopped: String, missed: String): Set<String> =
        keys("over", names) + keys("stopped", stopped) + keys("missed", missed)

    private fun keys(kind: String, list: String): Set<String> =
        if (list.isEmpty()) emptySet() else list.split(", ").mapTo(HashSet()) { kind + ":" + it.replace(DELAY, "") }
}
