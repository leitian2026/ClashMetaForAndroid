package com.github.kr328.clash.common.custom

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** CUSTOM #180: one successful write of a country-IP rule. [lines] are ready-to-show texts ("US：old → new"). */
data class ProxyIpHistoryEntry(val at: Long, val trigger: String, val node: String, val lines: List<String>)

/** CUSTOM #180: pure helpers of the write history kept inside the rule file (newest first, at most [MAX_ENTRIES]). */
object ProxyIpHistory {
    const val MAX_ENTRIES = 30
    const val NO_IP_CHANGE = "写入内容有变化（IP 未变）"
    private const val MAX_LINES = 4
    private const val MAX_IPS = 3

    /** One line per key (country in hosts mode, node name in server mode) whose IPs differ; at most [MAX_LINES] lines. */
    fun diffLines(previous: Map<String, List<String>>, next: Map<String, List<String>>): List<String> {
        val changed = next.filter { (key, ips) -> ips != previous[key].orEmpty() }
            .map { (key, ips) -> key + "：" + ipText(previous[key].orEmpty()) + " → " + ipText(ips) }
        if (changed.isEmpty()) return listOf(NO_IP_CHANGE)
        return if (changed.size <= MAX_LINES) changed else changed.take(MAX_LINES) + ("…等 " + changed.size + " 项")
    }

    /** CUSTOM #180: the line that names the IPs the reachability check dropped in this write ("" when none). */
    fun excludedLine(excluded: Set<String>): String {
        if (excluded.isEmpty()) return ""
        val shown = excluded.take(MAX_IPS).joinToString(", ")
        return "排除不通的 IP：" + if (excluded.size > MAX_IPS) shown + " 等 " + excluded.size + " 个" else shown
    }

    private fun ipText(ips: List<String>): String {
        if (ips.isEmpty()) return "无"
        val shown = ips.take(MAX_IPS).joinToString(", ")
        return if (ips.size > MAX_IPS) shown + " 等 " + ips.size + " 个" else shown
    }

    /** [entry] first, then the older ones, cut to [MAX_ENTRIES]. */
    fun add(history: List<ProxyIpHistoryEntry>, entry: ProxyIpHistoryEntry): List<ProxyIpHistoryEntry> =
        (listOf(entry) + history).take(MAX_ENTRIES)

    /** Same day "HH:mm", same year "MM-dd HH:mm", otherwise "yyyy-MM-dd HH:mm". */
    fun clock(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val applied = Calendar.getInstance(zone).apply { timeInMillis = at }
        val current = Calendar.getInstance(zone).apply { timeInMillis = now }
        val sameYear = applied.get(Calendar.YEAR) == current.get(Calendar.YEAR)
        val sameDay = sameYear && applied.get(Calendar.DAY_OF_YEAR) == current.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else if (sameYear) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
        return SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = zone }.format(Date(at))
    }

    /** "12-03 22:40 · trigger · node" and the lines below it, each indented; empty trigger or node are left out. */
    fun format(entry: ProxyIpHistoryEntry, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val head = listOf(clock(entry.at, now, zone), entry.trigger, entry.node).filter { it.isNotBlank() }.joinToString(" · ")
        return head + entry.lines.joinToString("") { "\n  $it" }
    }
}
