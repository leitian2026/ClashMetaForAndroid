package com.github.kr328.clash.common.custom

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** #180: pure texts shown for a rule's last run. */
object ProxyIpResultText {
    private const val MAX_LINES = 20

    /** Result of an automatic run whose followed node has an IP as server: nothing is written, the node name is still followed. */
    const val IP_LITERAL_SKIPPED = "该节点 server 是 IP，hosts 键无意义，已跳过"

    /** Hosts mode: a country has fewer candidates than asked; every candidate is written. */
    fun hostsShortage(country: String, written: Int): String = "$country 只有 $written 个候选，已写入 $written 个"

    /** First part of the result: how many entries (countries in hosts mode, nodes in server mode) got other IPs. */
    fun head(changed: Int, hosts: Boolean): String = when {
        changed <= 0 -> "应用完成，IP 无变化"
        hosts -> "应用完成，$changed 个国家有变化"
        else -> "应用完成，$changed 个节点有变化"
    }

    /**
     * Home card line: the result followed by the time of the last real write, no brackets and no "前"
     * (same year "MM-dd HH:mm", otherwise "yyyy-MM-dd HH:mm"). Without a time ([appliedAt] <= 0) the result alone.
     */
    fun withTime(result: String, appliedAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        if (appliedAt <= 0L) return result
        val sameYear = Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.YEAR) ==
            Calendar.getInstance(zone).apply { timeInMillis = appliedAt }.get(Calendar.YEAR)
        val format = SimpleDateFormat(if (sameYear) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = zone }
        return result + " " + format.format(java.util.Date(appliedAt))
    }

    /** Second line of a node row: what its chosen countries currently have written ("JP：a、b；US：c"); empty when nothing. */
    fun nodeWritten(countries: Set<String>, written: Map<String, List<String>>): String {
        val parts = countries.sorted().mapNotNull { code -> written[code]?.takeIf { it.isNotEmpty() }?.let { code + "：" + it.joinToString("、") } }
        return if (parts.isEmpty()) "" else "当前写入：" + parts.joinToString("；")
    }

    /** The IPs written by the last run: keys are country codes (hosts) or node names (server). Empty when nothing was written. */
    fun written(ips: Map<String, List<String>>): String {
        val entries = ips.entries.filter { it.value.isNotEmpty() }
        if (entries.isEmpty()) return ""
        return buildString {
            append("当前写入：")
            entries.take(MAX_LINES).forEach { append('\n').append(it.key).append("：").append(it.value.joinToString("、")) }
            if (entries.size > MAX_LINES) append("\n…等 ").append(entries.size).append(" 项")
        }
    }
}
