package com.github.kr328.clash.common.custom

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** CUSTOM #180: how one IP of a write changed: unchanged, new, or gone. */
enum class ProxyIpMark { Kept, Added, Removed }

data class ProxyIpRow(val ip: String, val mark: ProxyIpMark)

/** [more] > 0: the record only kept the first IPs of a longer list (records written before the full lists were stored). */
data class ProxyIpBlock(val key: String, val rows: List<ProxyIpRow>, val more: Int = 0)

/** [repeat] > 1: that many consecutive writes that changed no IP, merged into this (the newest) one. */
data class ProxyIpEntryView(
    val entry: ProxyIpHistoryEntry,
    val clock: String,
    val blocks: List<ProxyIpBlock>,
    val notes: List<String>,
    val added: Int,
    val removed: Int,
    val noChange: Boolean,
    val repeat: Int,
)

/** CUSTOM #180: how many IPs of one key the newest write added and removed. */
data class ProxyIpKeyCount(val key: String, val added: Int, val removed: Int)

/** [daysAgo] 0 = today, 1 = yesterday; [dateText] is the date for older (or future) days. */
data class ProxyIpDayGroup(val daysAgo: Int, val dateText: String, val items: List<ProxyIpEntryView>)

/** CUSTOM #180: pure view model of the write history page (rows with +/− marks, day groups, merged no-change writes, plain text). */
object ProxyIpHistoryView {
    private const val ARROW = " → "
    private const val SEPARATOR = "："
    private const val NO_CHANGE_TEXT = "IP 未变"
    private const val DAY_MS = 86_400_000L
    private val LEGACY_TAIL = Regex("^(.*) 等 (\\d+) 个$")

    private class Parsed(val blocks: List<ProxyIpBlock>, val notes: List<String>, val noChange: Boolean)

    /** IPv4 numerically, then everything else (IPv6) as text, so the same IPs always come in the same order. */
    fun sortIps(ips: Collection<String>): List<String> =
        ips.sortedWith(compareBy<String>({ if (v4Key(it) != null) 0 else 1 }, { v4Key(it) ?: it }))

    private fun v4Key(ip: String): String? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        if (numbers.any { it !in 0..255 }) return null
        return numbers.joinToString(".") { it.toString().padStart(3, '0') }
    }

    private fun blockOf(key: String, before: List<String>, after: List<String>, more: Int = 0): ProxyIpBlock {
        val old = before.toSet()
        val current = after.toSet()
        val rows = ArrayList<ProxyIpRow>()
        sortIps(current).forEach { rows += ProxyIpRow(it, if (it in old) ProxyIpMark.Kept else ProxyIpMark.Added) }
        sortIps(old.filter { it !in current }).forEach { rows += ProxyIpRow(it, ProxyIpMark.Removed) }
        return ProxyIpBlock(key, rows, more)
    }

    /** "a, b, c 等 5 个" → (a, b, c) and 5; "无" → nothing. */
    private fun legacyIps(text: String): Pair<List<String>, Int> {
        if (text == "无") return Pair(emptyList(), 0)
        val match = LEGACY_TAIL.matchEntire(text)
        val body = if (match != null) match.groupValues[1] else text
        val total = match?.groupValues?.get(2)?.toIntOrNull() ?: 0
        return Pair(body.split(", ").map { it.trim() }.filter { it.isNotEmpty() }, total)
    }

    /** A record written before the full lists were stored: "key：old → new" (IP lists never contain a full-width colon). */
    private fun legacyBlock(line: String): ProxyIpBlock? {
        val arrow = line.indexOf(ARROW)
        if (arrow < 0) return null
        val left = line.substring(0, arrow)
        val separator = left.lastIndexOf(SEPARATOR)
        if (separator < 0) return null
        val (before, beforeTotal) = legacyIps(left.substring(separator + SEPARATOR.length))
        val (after, afterTotal) = legacyIps(line.substring(arrow + ARROW.length))
        return blockOf(left.substring(0, separator), before, after, if (afterTotal > 0) afterTotal else beforeTotal)
    }

    private fun parse(entry: ProxyIpHistoryEntry): Parsed {
        val blocks = ArrayList<ProxyIpBlock>()
        val notes = ArrayList<String>()
        var noChange = false
        if (entry.changes.isNotEmpty()) {
            entry.changes.forEach { blocks += blockOf(it.key, it.before, it.after) }
            notes += entry.notes
        } else {
            entry.lines.forEach { line ->
                if (line == ProxyIpHistory.NO_IP_CHANGE) {
                    noChange = true
                } else {
                    val block = legacyBlock(line)
                    if (block != null) blocks += block else notes += line
                }
            }
            if (blocks.isEmpty() && entry.lines.isEmpty()) noChange = true
        }
        return Parsed(blocks, notes, noChange)
    }

    /** The IPs this write added, per key (what the rule page marks with "+"). */
    fun addedIps(entry: ProxyIpHistoryEntry?): Map<String, Set<String>> {
        if (entry == null) return emptyMap()
        return parse(entry).blocks.associate { block -> block.key to block.rows.filter { it.mark == ProxyIpMark.Added }.map { it.ip }.toSet() }
    }

    /** The keys that really changed in [entry], with their counts (the home card's "US +1 −1"). */
    fun keyCounts(entry: ProxyIpHistoryEntry?): List<ProxyIpKeyCount> {
        if (entry == null) return emptyList()
        return parse(entry).blocks.map { block ->
            ProxyIpKeyCount(block.key, block.rows.count { it.mark == ProxyIpMark.Added }, block.rows.count { it.mark == ProxyIpMark.Removed })
        }.filter { it.added + it.removed > 0 }
    }

    private fun entryView(entry: ProxyIpHistoryEntry, zone: TimeZone): ProxyIpEntryView {
        val parsed = parse(entry)
        val rows = parsed.blocks.flatMap { it.rows }
        val clock = SimpleDateFormat("HH:mm", Locale.ROOT).apply { timeZone = zone }.format(Date(entry.at))
        return ProxyIpEntryView(
            entry, clock, parsed.blocks, parsed.notes,
            rows.count { it.mark == ProxyIpMark.Added }, rows.count { it.mark == ProxyIpMark.Removed },
            parsed.noChange && parsed.blocks.isEmpty(), 1,
        )
    }

    private fun dayStart(at: Long, zone: TimeZone): Long = Calendar.getInstance(zone).apply {
        timeInMillis = at
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun dateText(at: Long, now: Long, zone: TimeZone): String {
        val sameYear = Calendar.getInstance(zone).apply { timeInMillis = at }.get(Calendar.YEAR) ==
            Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.YEAR)
        return SimpleDateFormat(if (sameYear) "MM-dd" else "yyyy-MM-dd", Locale.ROOT).apply { timeZone = zone }.format(Date(at))
    }

    /** Consecutive writes that changed no IP become one row with a count (the newest one stands for them). */
    private fun collapse(views: List<ProxyIpEntryView>): List<ProxyIpEntryView> {
        val result = ArrayList<ProxyIpEntryView>()
        views.forEach { view ->
            val last = result.lastOrNull()
            if (view.noChange && last != null && last.noChange) result[result.size - 1] = last.copy(repeat = last.repeat + 1) else result += view
        }
        return result
    }

    /** [history] (newest first) grouped by local calendar day, in the same order. Built once when the page opens. */
    fun groups(history: List<ProxyIpHistoryEntry>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<ProxyIpDayGroup> {
        val today = dayStart(now, zone)
        return history.groupBy { dayStart(it.at, zone) }.map { (day, entries) ->
            val daysAgo = ((today - day) / DAY_MS.toDouble()).roundToInt()
            ProxyIpDayGroup(daysAgo, dateText(entries.first().at, now, zone), collapse(entries.map { entryView(it, zone) }))
        }
    }

    private fun mark(mark: ProxyIpMark): String = when (mark) {
        ProxyIpMark.Added -> "+"
        ProxyIpMark.Removed -> "−"
        ProxyIpMark.Kept -> " "
    }

    /** One record as text for copying: full date, trigger, node, then every key with "+" / "−" IPs. */
    fun entryText(entry: ProxyIpHistoryEntry, zone: TimeZone = TimeZone.getDefault()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = zone }.format(Date(entry.at))
        val head = listOf(stamp, entry.trigger, entry.node).filter { it.isNotBlank() }.joinToString(" · ")
        val parsed = parse(entry)
        val body = ArrayList<String>()
        parsed.blocks.forEach { block ->
            body += "  " + block.key + SEPARATOR
            block.rows.forEach { body += "    " + mark(it.mark) + " " + it.ip }
            if (block.more > 0) body += "    …共 " + block.more + " 个"
        }
        if (parsed.noChange && parsed.blocks.isEmpty()) body += "  $NO_CHANGE_TEXT"
        parsed.notes.forEach { body += "  $it" }
        return (listOf(head) + body).joinToString("\n")
    }

    /** The whole history as text for copying, newest first; nothing is merged or left out. */
    fun plainText(history: List<ProxyIpHistoryEntry>, zone: TimeZone = TimeZone.getDefault()): String =
        history.joinToString("\n\n") { entryText(it, zone) }
}
