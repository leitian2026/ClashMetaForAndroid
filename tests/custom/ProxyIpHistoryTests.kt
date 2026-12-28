package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpChange
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpHistoryEntry
import com.github.kr328.clash.common.custom.ProxyIpHistoryView
import com.github.kr328.clash.common.custom.ProxyIpHomeState
import com.github.kr328.clash.common.custom.ProxyIpKeyCount
import com.github.kr328.clash.common.custom.ProxyIpMark
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpRow
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import java.util.TimeZone

object ProxyIpHistoryTests {
    fun run() {
        check(ProxyIpResultText.portChange("443", "8443") == "端口 443→8443", "a port change is named")
        check(ProxyIpResultText.portChange("443", "443").isEmpty() && ProxyIpResultText.portChange(null, "443").isEmpty() && ProxyIpResultText.portChange("443", null).isEmpty() && ProxyIpResultText.portChange("", "443").isEmpty(), "no change or an unknown port says nothing")
        val withPort = ProxyIpHistory.newEntry(1L, "手动应用", "n", mapOf("US" to listOf("1.1.1.1")), mapOf("US" to listOf("3.3.3.3")), "排除不通的 IP：9.9.9.9", "端口 443→8443")
        check(withPort.notes == listOf("端口 443→8443", "排除不通的 IP：9.9.9.9") && withPort.lines.last() == "排除不通的 IP：9.9.9.9" && withPort.lines.contains("端口 443→8443"), "the history entry names the port change before the other note")
        check(ProxyIpHistory.newEntry(1L, "", "n", emptyMap(), mapOf("US" to listOf("3.3.3.3")), "").notes.isEmpty(), "an entry without port change or note has no notes")
        check(ProxyIpResultText.compact("2 个国家有变化；端口 443→8443") == "2 个国家有变化；端口 443→8443", "a short result is left as it is")
        check(ProxyIpResultText.compact("核心校验失败，保留原配置：x") == "核心校验失败，保留原配置：x", "a single message is left as it is")
        val longResult = "1 个国家有变化；5 个来源节点未读取；同端口候选不足，本次写入 1 个（端口 443）；其他端口候选：8443 有 5 个；端口 443→8443；JP：端口 443 与已处理国家不同，已跳过；端口 8443 候选更多，约 10 分钟后仍是它时再换"
        check(
            ProxyIpResultText.compact(longResult) == "1 个国家有变化；同端口候选不足，本次写入 1 个（端口 443）；其他端口候选：8443 有 5 个；端口 443→8443（另有 3 条，规则页可看全部）",
            "a long result keeps the head, the port change and the shortage, and counts the rest",
        )
        val notes = ProxyIpResultText.compact("头；a；b；端口 1→2；c；d；已跳过 x", 2)
        check(notes == "头；端口 1→2；已跳过 x（另有 4 条，规则页可看全部）", "a port change first, then a skipped or failed note, the rest is counted")
        val joined = ProxyIpResultText.compact("头；其他；同端口候选不足，本次写入 1 个（端口 443）；其他端口候选：8443 有 5 个；zzz", 1)
        check(joined == "头；同端口候选不足，本次写入 1 个（端口 443）；其他端口候选：8443 有 5 个（另有 2 条，规则页可看全部）", "the other-ports part stays with its shortage message")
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
        runView(zone, at)
    }

    /** The +/− view model of the history page (day groups, merged no-change writes, old records, plain text). */
    private fun runView(zone: TimeZone, at: Long) {
        val before = mapOf("US" to listOf("1.1.1.1", "2.2.2.2"))
        val after = mapOf("US" to listOf("2.2.2.2", "3.3.3.3"))
        check(
            ProxyIpHistory.diffChanges(before, after) == listOf(ProxyIpChange("US", listOf("1.1.1.1", "2.2.2.2"), listOf("2.2.2.2", "3.3.3.3"))),
            "changes keep the real IP lists",
        )
        val written = ProxyIpHistory.newEntry(at, "订阅更新", "n", before, after, "排除不通的 IP：9.9.9.9")
        check(written.lines == listOf("US：1.1.1.1, 2.2.2.2 → 2.2.2.2, 3.3.3.3", "排除不通的 IP：9.9.9.9"), "the text lines stay as before")
        check(written.changes.size == 1 && written.notes == listOf("排除不通的 IP：9.9.9.9"), "the note is kept apart from the changes")
        val same = ProxyIpHistory.newEntry(at, "", "", before, before, "")
        check(same.changes.isEmpty() && same.notes.isEmpty() && same.lines == listOf(ProxyIpHistory.NO_IP_CHANGE), "no IP change: only the old text line")
        val big = ProxyIpHistory.newEntry(at, "", "", emptyMap(), (1..10).associate { "K$it" to listOf("9.9.9.$it") }, "")
        check(big.changes.size == ProxyIpHistory.MAX_CHANGES && big.notes == listOf("…等 10 项"), "more keys than stored are counted in a note")

        val ips = ProxyIpHistoryView.sortIps(listOf("10.0.0.2", "9.0.0.10", "2001:db8::1", "10.0.0.10", "9.0.0.9"))
        check(ips == listOf("9.0.0.9", "9.0.0.10", "10.0.0.2", "10.0.0.10", "2001:db8::1"), "IPv4 sorts numerically, IPv6 after it")

        val group = ProxyIpHistoryView.groups(listOf(written), at, zone).single()
        val item = group.items.single()
        check(group.daysAgo == 0 && item.clock == "22:13", "same day: today, clock only")
        check(
            item.blocks.single().rows == listOf(
                ProxyIpRow("2.2.2.2", ProxyIpMark.Kept), ProxyIpRow("3.3.3.3", ProxyIpMark.Added), ProxyIpRow("1.1.1.1", ProxyIpMark.Removed),
            ),
            "kept and new IPs sorted, gone IPs last",
        )
        check(item.added == 1 && item.removed == 1 && !item.noChange && item.notes == written.notes, "counts and notes")
        check(ProxyIpHistoryView.addedIps(written) == mapOf("US" to setOf("3.3.3.3")) && ProxyIpHistoryView.addedIps(null).isEmpty(), "added IPs per key")

        val legacy = ProxyIpHistoryEntry(at, "", "", listOf("US：1.1.1.1, 2.2.2.2 → 3.3.3.3, 4.4.4.4 等 5 个", "…等 6 项"))
        val old = ProxyIpHistoryView.groups(listOf(legacy), at, zone).single().items.single()
        check(old.blocks.single().more == 5 && old.added == 2 && old.removed == 2 && old.notes == listOf("…等 6 项"), "an old record is read from its text lines")
        val first = ProxyIpHistoryEntry(at, "", "", listOf("US：无 → 3.3.3.3"))
        check(ProxyIpHistoryView.groups(listOf(first), at, zone).single().items.single().blocks.single().rows == listOf(ProxyIpRow("3.3.3.3", ProxyIpMark.Added)), "first write: only new IPs")

        val day = 86_400_000L
        val unchanged = ProxyIpHistoryEntry(at, "订阅更新", "", listOf(ProxyIpHistory.NO_IP_CHANGE))
        val failed = ProxyIpHistoryEntry(at - 500L, "手动应用", "", listOf("结果：目标配置正在编辑或已变化，本次跳过"))
        val failedView = ProxyIpHistoryView.groups(listOf(failed), at, zone).single().items.single()
        check(!failedView.noChange && failedView.notes == failed.lines, "a skipped attempt is shown as a result, not as an unchanged IP")
        val groups = ProxyIpHistoryView.groups(
            listOf(unchanged, unchanged.copy(at = at - 1_000L), written.copy(at = at - 2_000L), unchanged.copy(at = at - 3_000L), written.copy(at = at - day), written.copy(at = at - 3 * day)),
            at, zone,
        )
        check(groups.map { it.daysAgo } == listOf(0, 1, 3) && groups[2].dateText == "11-30", "grouped by day: today, yesterday, then the date")
        check(groups[0].items.size == 4 && groups[0].items.map { it.repeat } == listOf(1, 1, 1, 1) && groups[0].items.take(2).all { it.noChange }, "every no-change attempt remains a separate row")
        check(ProxyIpHistoryView.groups(listOf(written.copy(at = at + 2 * day)), at, zone).single().daysAgo == -2, "a record from the future is neither today nor yesterday")

        check(
            ProxyIpHistoryView.entryText(written, zone) == "2025-12-03 22:13 · 订阅更新 · n\n  US：\n" + " ".repeat(6) + "2.2.2.2\n    + 3.3.3.3\n    − 1.1.1.1\n  排除不通的 IP：9.9.9.9",
            "copy text of one record",
        )
        check(ProxyIpHistoryView.plainText(listOf(unchanged, unchanged), zone).split("\n\n").size == 2, "the plain text keeps every record")

        check(ProxyIpHistoryView.keyCounts(written) == listOf(ProxyIpKeyCount("US", 1, 1)) && ProxyIpHistoryView.keyCounts(same).isEmpty() && ProxyIpHistoryView.keyCounts(null).isEmpty(), "per-key counts of a write")
        val rule = ProxyIpSourceRule("", "u1", ProxyIpSourceRule.Mode.Hosts)
            .copy(lastResult = "应用完成，1 个国家有变化", lastAppliedAt = at, lastWrittenIps = after, history = listOf(written))
        val home = ProxyIpHomeState.of(rule, at + 3_600_000L, zone)
        check(home.result == "1 个国家有变化" && !home.failed && home.trigger == "订阅更新" && home.changes == listOf(ProxyIpKeyCount("US", 1, 1)), "home card: result, newest write")
        check(home.writtenIps == setOf("2.2.2.2", "3.3.3.3") && home.targetUuid == "u1" && home.time.startsWith("上次写入 1 小时前"), "home card: IPs to mark, target, time")
        check(home.withTime(at + 120_000L, zone).time.startsWith("上次写入 2 分钟前"), "home card: only the time part is redone")
        check(ProxyIpHomeState.of(rule.copy(lastResult = ProxyIpResultText.REACH_NOT_TESTED, history = emptyList()), at, zone).let { it.failed && it.changes.isEmpty() && it.trigger.isEmpty() }, "home card: a failed run, no history")
        check(home.backups.isEmpty(), "home card: no backup line without a backup in use")
        val backed = ProxyIpHomeState.of(rule.copy(lastBackups = mapOf("US" to "JP")), at, zone)
        check(backed.backups.startsWith("备用中：US") && backed.backups.contains(" → JP") && backed.withTime(at + 60_000L, zone).backups == backed.backups, "home card: a backup line while a backup is in use, kept by the time refresh")
        val serverBacked = ProxyIpHomeState.of(rule.copy(mode = ProxyIpSourceRule.Mode.Server, lastBackups = mapOf("US" to "JP"), lastBackupNodes = mapOf("联通 US" to "JP")), at, zone)
        check(serverBacked.backups == "备用中：联通 US → JP 日本", "home card: server mode names the target node, not the country")
        check(ProxyIpHomeState.of(rule.copy(mode = ProxyIpSourceRule.Mode.Server, lastBackups = mapOf("US" to "JP")), at, zone).backups.isEmpty(), "home card: server mode without node marks has no backup line")
        val cleared = backed.cleared(backed.clearKey)
        check(cleared.result.isEmpty() && cleared.changes.isEmpty() && cleared.trigger.isEmpty() && !cleared.clearable && cleared.backups == backed.backups && cleared.time == backed.time, "home card: clear keeps the backup line and write time")
        check(backed.withTime(at + 60_000L, zone).clearKey == backed.clearKey, "home card: time passing does not undo clear")
        check(backed.copy(result = "应用完成，IP 无变化").cleared(backed.clearKey).clearable && backed.copy(appliedAt = at + 1).cleared(backed.clearKey).clearable, "home card: a new result or write shows again")
        check(backed.cleared(null) == backed, "home card: nothing cleared yet")
    }
}
