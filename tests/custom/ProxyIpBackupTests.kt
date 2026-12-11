package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpBackup.IpCount

object ProxyIpBackupTests { // #180
    fun run() {
        val ips = mapOf("US" to emptyList<String>(), "HK" to listOf("1.1.1.1"))
        check(ProxyIpBackup.empty(listOf("US", "HK"), ips, emptySet()) == listOf("US"), "only the country without IPs is empty")
        check(ProxyIpBackup.empty(listOf("US"), ips, setOf("US")).isEmpty(), "an incomplete country (unresolved domain) is not empty")
        check(ProxyIpBackup.empty(listOf("DE"), ips, emptySet()) == listOf("DE"), "a country missing from the pools is empty")

        check(ProxyIpBackup.usable(listOf("jp", "JP", " ", "US", "SG", "KR"), setOf("US")) == listOf("JP", "SG"), "backups drop repeats, blanks and selected countries, keep two")
        check(ProxyIpBackup.usable(emptyList(), setOf("US")).isEmpty(), "no backups gives none")

        val backupIps = mapOf("JP" to listOf("2.2.2.2", "2.2.2.3"), "SG" to listOf("3.3.3.3"))
        val one = ProxyIpBackup.fill(listOf("US"), listOf("JP", "SG"), backupIps, ips)
        check(one.ips["US"] == listOf("2.2.2.2", "2.2.2.3") && one.used == mapOf("US" to "JP"), "the first backup with IPs fills the empty country")
        check(one.ips["HK"] == listOf("1.1.1.1"), "a country with IPs is untouched")
        val skip = ProxyIpBackup.fill(listOf("US"), listOf("KR", "SG"), backupIps, ips)
        check(skip.used == mapOf("US" to "SG"), "a backup without IPs is skipped")
        val two = ProxyIpBackup.fill(listOf("US", "DE"), listOf("JP", "SG"), backupIps, mapOf("US" to emptyList(), "DE" to emptyList()))
        check(two.used == mapOf("US" to "JP", "DE" to "SG"), "each backup serves one country")
        val short = ProxyIpBackup.fill(listOf("US", "DE"), listOf("JP"), backupIps, mapOf("US" to emptyList(), "DE" to emptyList()))
        check(short.used == mapOf("US" to "JP") && short.ips["DE"].isNullOrEmpty(), "with no backup left the country stays empty")
        val none = ProxyIpBackup.fill(listOf("US"), listOf("KR"), backupIps, ips)
        check(none.used.isEmpty() && none.ips == ips, "no backup with IPs changes nothing")
        check(ProxyIpBackup.note(mapOf("US" to "JP", "DE" to "SG")) == "US 暂无 IP，用备用 JP；DE 暂无 IP，用备用 SG", "note names each country and its backup")

        val servers = mapOf(
            "US" to listOf("a.example.com", "b.example.com.", "8.8.8.8"),
            "JP" to listOf("c.example.com", "d.example.com"),
            "HK" to listOf("e.example.com"),
        )
        val resolved = mapOf(
            "a.example.com" to listOf("1.1.1.1", "1.1.1.2"), "b.example.com" to listOf("1.1.1.2", "1.1.1.3"),
            "c.example.com" to listOf("2.2.2.2"), "e.example.com" to emptyList(),
        )
        val counts = ProxyIpBackup.count(servers, resolved, { it == "8.8.8.8" }, { it.contains('.') && it.any(Char::isLetter) })
        check(counts["US"] == IpCount(4, false), "distinct IPs of domains and literals are counted once")
        check(counts["JP"] == IpCount(1, true, 1), "a domain without a cached answer makes the country partial and is counted")
        check(counts["HK"] == IpCount(0, true, 1), "an empty answer counts as unresolved")

        check(ProxyIpBackup.parseCounts(ProxyIpBackup.encodeCounts(counts)) == counts, "counts survive the bridge text")
        check(ProxyIpBackup.parseCounts("garbage\nUS x 0\nJP 3 1") == mapOf("JP" to IpCount(3, true)), "unreadable lines are skipped")
        check(ProxyIpBackup.parseCounts("").isEmpty(), "empty text gives no counts")
        check(ProxyIpBackup.parseCounts("JP 3 1 2\nUS 4 0 0") == mapOf("JP" to IpCount(3, true, 2), "US" to IpCount(4, false, 0)), "the fourth field carries the unresolved domains")
        check(ProxyIpBackup.parseCounts("JP 3 1") == mapOf("JP" to IpCount(3, true, 0)), "an older three-field answer reads as zero unresolved domains")
        check(ProxyIpBackup.parseCounts("JP 3 1 -5") == mapOf("JP" to IpCount(3, true, 0)), "a negative unresolved figure is clamped")
        check(ProxyIpBackup.hasUnresolved(counts) && !ProxyIpBackup.hasUnresolved(mapOf("US" to IpCount(4, false))) && !ProxyIpBackup.hasUnresolved(emptyMap()), "unresolved domains are found")
        check(ProxyIpBackup.count(mapOf("US" to listOf("a.example.com", "A.example.com.")), emptyMap(), { false }, { true })["US"] == IpCount(0, true, 1), "the same domain written twice counts once")

        val prev = mapOf("US" to "JP", "DE" to "SG", "FR" to "KR", "XX" to "JP")
        val kept = ProxyIpBackup.next(prev, listOf("US", "DE", "FR"), mapOf("US" to listOf("9.9.9.9"), "DE" to emptyList()), setOf("FR"), mapOf("DE" to "KR"))
        check(kept == mapOf("FR" to "KR", "DE" to "KR"), "own IPs again drops the mark, an incomplete country keeps it, a new stand-in replaces it, unselected is dropped")
        check(ProxyIpBackup.next(mapOf("US" to "JP"), listOf("US"), emptyMap(), emptySet(), emptyMap()) == mapOf("US" to "JP"), "still empty with no stand-in: the mark stays with the kept IPs")

        check(ProxyIpBackup.line(emptyMap()).isEmpty(), "no backup in use gives no home line")
        check(ProxyIpBackup.line(mapOf("US" to "JP")) == "备用中：US → JP", "home line names the country and its backup")
        check(ProxyIpBackup.line(mapOf("US" to "JP", "DE" to "SG")) == "备用中：US → JP；DE → SG", "home line lists every backup in use")
        check(ProxyIpBackup.line(mapOf("US" to "JP")) { "<$it>" } == "备用中：<US> → <JP>", "home line uses the label function")

        check(ProxyIpBackup.countLabel(IpCount(12, false)) == "12 个 IP", "complete count")
        check(ProxyIpBackup.countLabel(IpCount(12, true)) == "12+ 个 IP", "partial count shows a plus")
        check(ProxyIpBackup.countLabel(IpCount(0, true)) == "未解析", "nothing resolved yet")
        check(ProxyIpBackup.countLabel(IpCount(0, true, 3)) == "未解析，3 个域名", "nothing resolved yet says how many domains wait")
        check(ProxyIpBackup.countLabel(IpCount(2, true, 3)) == "2+ 个 IP", "a partly resolved country still shows the plus")

        check(ProxyIpBackup.missing(listOf("jp", "US", " "), setOf("US", "SG")) == listOf("JP"), "a backup the source no longer has is reported, blanks are not")
        check(ProxyIpBackup.missing(listOf("JP"), setOf("JP")).isEmpty() && ProxyIpBackup.missing(emptyList(), setOf("JP")).isEmpty(), "a backup the source still has is fine")
        check(ProxyIpBackup.unusableNote(listOf("JP"), listOf("SG")) == "备用 JP 在订阅中已不存在；备用 SG 没有可用 IP", "the note names each unusable backup and why")
        check(ProxyIpBackup.unusableNote(emptyList(), emptyList()).isEmpty(), "nothing to report gives no note")
        val marks = ProxyIpBackup.nodeMarks(mapOf("联通 US" to "US", "电信 US" to "US", "移动 DE" to "DE", "x" to "FR"), mapOf("US" to "JP", "FR" to "KR"), setOf("联通 US", "移动 DE", "x"))
        check(marks == mapOf("联通 US" to "JP", "x" to "KR"), "only written nodes of a country on a backup carry the mark")
        check(ProxyIpBackup.nodeLine(emptyMap()).isEmpty(), "no marked node gives no home line")
        check(ProxyIpBackup.nodeLine(mapOf("联通 US" to "JP"), { "<$it>" }) == "备用中：联通 US → <JP>", "server mode home line names the node and the backup")
        check(ProxyIpBackup.nodeLine(mapOf("a" to "JP", "b" to "JP", "c" to "SG", "d" to "SG", "e" to "KR")) == "备用中：a → JP；b → JP；c → SG；等 5 个", "the home line shows three nodes and the rest as a number")
        check(ProxyIpBackup.countLabel(IpCount(0, false)) == "0 个 IP", "really none")
        check(ProxyIpBackup.countLabel(null) == "未知", "no figure for the country")
        check(ProxyIpBackup.withCount("US 美国", "US", counts) == "US 美国（4 个 IP）", "label with count")
        check(ProxyIpBackup.withCount("US 美国", "US", emptyMap()) == "US 美国", "no counts known: the label alone")
    }
}
