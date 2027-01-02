package com.github.kr328.clash.service.custom

// CUSTOM (CUSTOM.md #185): which group test notices there are, so that the notification sounds only for a new one.
object GroupAlertKeys {
    /** [names], [stopped]: group names joined by ", ". */
    fun of(names: String, stopped: String): Set<String> = keys("over", names) + keys("stopped", stopped)

    private fun keys(kind: String, list: String): Set<String> =
        if (list.isEmpty()) emptySet() else list.split(", ").mapTo(HashSet()) { "$kind:$it" }
}
