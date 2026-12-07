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
        check(counts["JP"] == IpCount(1, true), "a domain without a cached answer makes the country partial")
        check(counts["HK"] == IpCount(0, true), "an empty answer counts as unresolved")

        check(ProxyIpBackup.parseCounts(ProxyIpBackup.encodeCounts(counts)) == counts, "counts survive the bridge text")
        check(ProxyIpBackup.parseCounts("garbage\nUS x 0\nJP 3 1") == mapOf("JP" to IpCount(3, true)), "unreadable lines are skipped")
        check(ProxyIpBackup.parseCounts("").isEmpty(), "empty text gives no counts")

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
        check(ProxyIpBackup.countLabel(IpCount(0, false)) == "0 个 IP", "really none")
        check(ProxyIpBackup.countLabel(null) == "未知", "no figure for the country")
        check(ProxyIpBackup.withCount("US 美国", "US", counts) == "US 美国（4 个 IP）", "label with count")
        check(ProxyIpBackup.withCount("US 美国", "US", emptyMap()) == "US 美国", "no counts known: the label alone")
    }
}
