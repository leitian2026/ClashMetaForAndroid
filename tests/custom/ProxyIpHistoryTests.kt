package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpHistoryEntry
import java.util.TimeZone

object ProxyIpHistoryTests { // CUSTOM #180
    fun run() {
        val old = mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("2.2.2.2"))
        val next = mapOf("US" to listOf("3.3.3.3"), "JP" to listOf("2.2.2.2"))
        check(ProxyIpHistory.diffLines(old, next) == listOf("US：1.1.1.1 → 3.3.3.3"), "only the changed key is listed")
        check(ProxyIpHistory.diffLines(emptyMap(), mapOf("US" to listOf("3.3.3.3"))) == listOf("US：无 → 3.3.3.3"), "first write shows no previous IP")
        check(ProxyIpHistory.diffLines(old, old) == listOf(ProxyIpHistory.NO_IP_CHANGE), "same IPs say so")
        check(
            ProxyIpHistory.diffLines(mapOf("US" to listOf("1.1.1.1")), mapOf("US" to listOf("a", "b", "c", "d", "e")))
                == listOf("US：1.1.1.1 → a, b, c 等 5 个"),
            "long IP lists are cut",
        )
        val many = (1..6).associate { "K$it" to listOf("9.9.9.$it") }
        val lines = ProxyIpHistory.diffLines(emptyMap(), many)
        check(lines.size == 5 && lines.last() == "…等 6 项", "more than four changed keys are summarised")

        val entries = (1..ProxyIpHistory.MAX_ENTRIES + 5).fold(emptyList<ProxyIpHistoryEntry>()) { list, index ->
            ProxyIpHistory.add(list, ProxyIpHistoryEntry(index.toLong(), "", "", emptyList()))
        }
        check(entries.size == ProxyIpHistory.MAX_ENTRIES, "history is cut to the maximum")
        check(entries.first().at == (ProxyIpHistory.MAX_ENTRIES + 5).toLong() && entries.last().at == 6L, "newest first, oldest dropped")

        val zone = TimeZone.getTimeZone("UTC")
        val at = 1_764_800_000_000L // 2025-12-03 22:13:20 UTC
        check(ProxyIpHistory.clock(at, at + 60_000L, zone) == "22:13", "same day shows the clock only")
        check(ProxyIpHistory.clock(at, at + 3 * 86_400_000L, zone) == "12-03 22:13", "same year adds the date")
        check(ProxyIpHistory.clock(at, at + 400 * 86_400_000L, zone) == "2025-12-03 22:13", "another year adds the year")
        val entry = ProxyIpHistoryEntry(at, "切换节点", "node-a", listOf("US：1.1.1.1 → 3.3.3.3"))
        check(ProxyIpHistory.format(entry, at, zone) == "22:13 · 切换节点 · node-a\n  US：1.1.1.1 → 3.3.3.3", "entry text")
        check(ProxyIpHistory.format(entry.copy(trigger = "", node = ""), at, zone).startsWith("22:13\n"), "empty trigger and node are left out")
    }
}
