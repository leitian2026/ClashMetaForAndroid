package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpResultText

object ProxyIpResultTextTests { // #180
    fun run() {
        check(ProxyIpResultText.head(0, true) == "应用完成，IP 无变化", "no change is stated")
        check(ProxyIpResultText.head(2, true) == "应用完成，2 个国家有变化", "hosts mode counts countries")
        check(ProxyIpResultText.head(3, false) == "应用完成，3 个节点有变化", "server mode counts nodes")
        check(ProxyIpResultText.hostsShortage("US", 1) == "US 只有 1 个候选，已写入 1 个", "hosts shortage names candidates and written count")
        check(!ProxyIpResultText.hostsShortage("US", 1).contains("保留原值"), "hosts shortage no longer says the value is kept")
        check(ProxyIpResultText.IP_LITERAL_SKIPPED == "该节点 server 是 IP，hosts 键无意义，已跳过", "IP server skip reason")
        check(ProxyIpResultText.nodeWritten(setOf("US", "JP"), mapOf("JP" to listOf("1.1.1.1", "2.2.2.2"), "US" to listOf("3.3.3.3"))) == "当前写入：JP：1.1.1.1、2.2.2.2；US：3.3.3.3", "node row lists its countries")
        check(ProxyIpResultText.nodeWritten(setOf("DE"), mapOf("JP" to listOf("1.1.1.1"))) == "" && ProxyIpResultText.nodeWritten(emptySet(), mapOf("JP" to listOf("1.1.1.1"))) == "", "nothing written for the node gives no line")
        check(ProxyIpResultText.written(emptyMap()) == "", "nothing written gives no text")
        check(ProxyIpResultText.written(mapOf("JP" to emptyList())) == "", "empty IP lists are skipped")
        check(
            ProxyIpResultText.written(mapOf("JP" to listOf("1.1.1.1", "2.2.2.2"), "US" to listOf("3.3.3.3"))) ==
                "当前写入：\nJP：1.1.1.1、2.2.2.2\nUS：3.3.3.3",
            "written IPs are listed per key",
        )
        val utc = java.util.TimeZone.getTimeZone("UTC")
        fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
            java.util.Calendar.getInstance(utc).apply { clear(); set(year, month - 1, day, hour, minute) }.timeInMillis
        val now = at(2026, 12, 2, 20, 0)
        check(ProxyIpResultText.withTime("应用完成，1 个国家有变化", at(2026, 12, 2, 14, 5), now, utc) == "应用完成，1 个国家有变化 · 上次写入 5 小时 55 分前 (14:05)", "same day shows hours and minutes ago plus HH:mm")
        check(ProxyIpResultText.withTime("应用完成，IP 无变化", at(2026, 12, 2, 18, 40), now, utc) == "应用完成，IP 无变化 · 上次写入 1 小时 20 分前 (18:40)", "result and write time are separated")
        check(ProxyIpResultText.writeTime(at(2026, 12, 2, 19, 0), now, utc) == "上次写入 1 小时前 (19:00)", "whole hours omit the minutes")
        check(ProxyIpResultText.writeTime(at(2026, 12, 2, 19, 41), now, utc) == "上次写入 19 分钟前 (19:41)", "under an hour shows minutes")
        check(ProxyIpResultText.writeTime(now - 30_000L, now, utc) == "上次写入 刚刚 (19:59)", "under a minute says just now")
        check(ProxyIpResultText.writeTime(at(2026, 12, 1, 22, 40), now, utc) == "上次写入 21 小时 20 分前 (12-01 22:40)", "yesterday shows MM-dd HH:mm")
        check(ProxyIpResultText.writeTime(at(2026, 11, 28, 20, 0), now, utc) == "上次写入 4 天前 (11-28 20:00)", "a day or more shows whole days")
        check(ProxyIpResultText.writeTime(at(2025, 12, 31, 23, 59), now, utc) == "上次写入 335 天前 (2025-12-31 23:59)", "other year shows the year")
        check(ProxyIpResultText.writeTime(now + 60_000L, now, utc) == "上次写入 20:01", "a time in the future shows the clock time alone")
        check(ProxyIpResultText.writeTime(0L, now, utc) == "" && ProxyIpResultText.withTime("应用完成，IP 无变化", 0L, now, utc) == "应用完成，IP 无变化", "no time keeps the result alone")
        check(ProxyIpResultText.withTime("应用完成，1 个国家有变化；IP 数量不足 1 个", at(2026, 1, 1, 0, 0), now, utc).endsWith("；IP 数量不足 1 个 · 上次写入 335 天前 (01-01 00:00)"), "time follows the notes")
        fun rule(at: Long, result: String) = com.github.kr328.clash.common.custom.ProxyIpSourceRule("s", "t", com.github.kr328.clash.common.custom.ProxyIpSourceRule.Mode.Hosts, lastAppliedAt = at, lastResult = result)
        val older = rule(100L, "应用完成，A")
        val newer = rule(200L, "应用完成，B")
        check(ProxyIpResultText.latestWritten(listOf(older, newer)) == newer && ProxyIpResultText.latestWritten(listOf(newer, older)) == newer, "the rule written last wins whatever the order")
        check(ProxyIpResultText.latestWritten(listOf(rule(0L, "x"), rule(300L, ""))) == null, "no write time or no result is skipped")
        check(ProxyIpResultText.latestWritten(listOf(rule(300L, ""), older)) == older, "a blank result does not hide an older valid rule")
        check(ProxyIpResultText.latestWritten(emptyList()) == null, "no rules gives nothing")
        check(ProxyIpResultText.shown("应用完成，IP 无变化") == "IP 无变化" && ProxyIpResultText.shown("应用完成，2 个国家有变化；IP 数量不足 1 个") == "2 个国家有变化；IP 数量不足 1 个", "the applied prefix is dropped for display")
        check(ProxyIpResultText.shown("核心校验失败") == "核心校验失败" && ProxyIpResultText.shown("") == "", "other results are shown as they are")
        check(ProxyIpResultText.head(0, true).startsWith("应用完成，") && ProxyIpResultText.shown(ProxyIpResultText.head(3, false)) == "3 个节点有变化", "shown matches what head writes")
        val failed = rule(50L, "来源配置不存在或超过 1 字节")
        val failedNever = rule(0L, "读取目标配置失败")
        check(ProxyIpResultText.homeRule(listOf(newer, failed, older)) == failed, "a failed rule is shown before a newer applied one")
        check(ProxyIpResultText.homeRule(listOf(newer, failedNever)) == failedNever, "a failure that never wrote still shows")
        check(ProxyIpResultText.homeRule(listOf(failedNever, failed)) == failed && ProxyIpResultText.homeRule(listOf(failed, failedNever)) == failed, "of several failures the one written most recently shows")
        check(ProxyIpResultText.homeRule(listOf(rule(100L, "应用完成，IP 无变化"), rule(200L, "应用完成，1 个国家有变化"))) == rule(200L, "应用完成，1 个国家有变化"), "no failure falls back to the newest write")
        val used = newer.copy(targetUuid = "active")
        check(ProxyIpResultText.homeRule(listOf(failed, used), "active") == used, "the profile in use is not covered by another rule's failure")
        check(ProxyIpResultText.homeRule(listOf(failed, used.copy(lastResult = "")), "active") == null, "the profile in use has not run yet")
        check(ProxyIpResultText.homeRule(listOf(newer, failed), "no-rule") == failed, "a profile without a rule keeps the old order")
        check(ProxyIpResultText.homeRule(emptyList()) == null && ProxyIpResultText.homeRule(listOf(rule(0L, ""))) == null, "nothing to show gives null")
        check(ProxyIpResultText.isFailure("该节点 server 是 IP，hosts 键无意义，已跳过") && !ProxyIpResultText.isFailure("应用完成，IP 无变化") && !ProxyIpResultText.isFailure(""), "failure is any non-blank result that is not an applied one")
        val many = (1..25).associate { "K$it" to listOf("1.1.1.$it") }
        val text = ProxyIpResultText.written(many)
        check(text.lines().size == 22 && text.endsWith("…等 25 项"), "long lists are cut at 20 lines")
    }
}
