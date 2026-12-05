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

    /** No result of the pre-apply reachability check matches this run (the files changed meanwhile): nothing is written. */
    const val REACH_NOT_TESTED = "没有取得节点测试结果（配置刚变化），本次不应用"

    /** Part of the result when IPs were tested through the node before they were written; [remembered] failures came from the 5-minute memory. */
    fun reachNote(tested: Int, failed: Int, remembered: Int = 0): String {
        val text = if (failed <= 0) "经节点测试 $tested 个 IP，均通" else "经节点测试 $tested 个 IP，$failed 个不通"
        return if (remembered > 0) text + "（其中 $remembered 个沿用 5 分钟内的不通记录）" else text
    }

    /** The test limit was reached before every IP to write was tested: nothing is written. */
    fun reachCapped(tested: Int, failed: Int): String = "经节点测试 $tested 个 IP，$failed 个不通，已达测试上限，本次不应用"

    /** Hosts mode: a country has fewer candidates than asked; every candidate is written. */
    /** #180: "端口 443→8443" when the target nodes move to another port; "" when nothing is known or nothing changes. */
    fun portChange(old: String?, new: String?): String =
        if (old.isNullOrEmpty() || new.isNullOrEmpty() || old == new) "" else "端口 $old→$new"

    fun hostsShortage(country: String, written: Int): String = "$country 只有 $written 个候选，已写入 $written 个"

    /** First part of the result: how many entries (countries in hosts mode, nodes in server mode) got other IPs. */
    fun head(changed: Int, hosts: Boolean): String = when {
        changed <= 0 -> "应用完成，IP 无变化"
        hosts -> "应用完成，$changed 个国家有变化"
        else -> "应用完成，$changed 个节点有变化"
    }

    /**
     * What the screens show for a stored result: the leading "应用完成，" is dropped ("IP 无变化", "2 个国家有变化"), because
     * the write time shown next to it already says it was applied. The stored text keeps the prefix (ProxyIpSelectionGate reads it).
     */
    fun shown(result: String): String = result.removePrefix("应用完成，")

    /**
     * "上次写入 1 小时 18 分前 (22:40)": how long ago the last real write was, plus its clock time (same day "HH:mm",
     * same year "MM-dd HH:mm", otherwise "yyyy-MM-dd HH:mm"). Empty when there is no time. Over 24 h the age is whole days;
     * a time in the future (clock moved back) shows the clock time alone. Pure arithmetic, no timers: callers format it when they draw.
     */
    fun writeTime(appliedAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        if (appliedAt <= 0L) return ""
        val applied = Calendar.getInstance(zone).apply { timeInMillis = appliedAt }
        val current = Calendar.getInstance(zone).apply { timeInMillis = now }
        val sameYear = applied.get(Calendar.YEAR) == current.get(Calendar.YEAR)
        val sameDay = sameYear && applied.get(Calendar.DAY_OF_YEAR) == current.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else if (sameYear) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
        val clock = SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = zone }.format(java.util.Date(appliedAt))
        val ago = ageText(now - appliedAt)
        return if (ago.isEmpty()) "上次写入 $clock" else "上次写入 $ago ($clock)"
    }

    /** "7 小时 41 分前" style text for an age, the one every screen uses. */
    fun age(millis: Long): String = ageText(millis)

    private fun ageText(millis: Long): String {
        if (millis < 0L) return ""
        val minutes = millis / 60_000L
        return when {
            minutes < 1L -> "刚刚"
            minutes < 60L -> "$minutes 分钟前"
            minutes < 24L * 60L -> (minutes / 60L).toString() + " 小时" + (if (minutes % 60L > 0L) " " + minutes % 60L + " 分" else "") + "前"
            else -> (minutes / (24L * 60L)).toString() + " 天前"
        }
    }

    /** A stored result that is not an applied one (errors and skips); the same test as ProxyIpSelectionGate's "applied" prefix. */
    fun isFailure(result: String): Boolean = result.isNotBlank() && !result.startsWith("应用完成")

    /**
     * Home card: the rule to show. A rule whose last run failed comes first (the one written most recently among them, ties keep
     * the first), so a failure on any rule is visible; otherwise [latestWritten]. Null when no rule has anything to show.
     */
    fun homeRule(rules: List<ProxyIpSourceRule>): ProxyIpSourceRule? =
        rules.filter { isFailure(it.lastResult) }.maxByOrNull { it.lastAppliedAt } ?: latestWritten(rules)

    /** Home card: of several rules, the one written most recently (ties keep the first); null when none has a time and a result. */
    fun latestWritten(rules: List<ProxyIpSourceRule>): ProxyIpSourceRule? =
        rules.filter { it.lastAppliedAt > 0L && it.lastResult.isNotBlank() }.maxByOrNull { it.lastAppliedAt }

    /** Home card line: the result, then [writeTime] after " · ". Without a time ([appliedAt] <= 0) the result alone. */
    fun withTime(result: String, appliedAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val time = writeTime(appliedAt, now, zone)
        return if (time.isEmpty()) result else "$result · $time"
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
