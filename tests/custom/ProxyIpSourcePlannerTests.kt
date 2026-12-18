package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.CandidateData
import com.github.kr328.clash.service.custom.ProxyIpSourcePlanner

object ProxyIpSourcePlannerTests { // #180
    private fun candidates(ips: Map<String, List<String>>) = CandidateData(
        ips = ips, sourcePorts = emptyMap(), nodeCountries = emptyMap(), unknownCount = 0, unknownNames = emptyList(),
        mismatchCount = 0, unreadableCount = 0, skippedDomains = 0, failedDomains = 0, ipv6Count = 0,
        incompleteCountries = emptySet(),
    )

    private fun portCandidates(ips: Map<String, List<String>>, ports: Map<String, Set<String>>) = candidates(ips).copy(sourcePorts = ports)

    private fun text(port: String) = "proxies:\n  - name: n1\n    type: vless\n    server: old.example\n    port: $port\nhosts:\n  old.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"

    private fun portRule(countries: List<String>, count: Int = 1) = ProxyIpSourceRule(
        sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Hosts,
        nodeCountries = mapOf("old.example" to countries.toSet()), countPerCountry = count, hostsDomain = "old.example", applyPort = true,
    )

    /** #180: holding a port change for one run, and the old IPs of a skipped country. */
    private fun holdTests() {
        val rule = portRule(listOf("US"), count = 2)
        val pool = portCandidates(
            mapOf("US" to listOf("1.1.1.1", "1.1.2.1", "1.1.3.1", "1.1.4.1")),
            mapOf("1.1.1.1" to setOf("443"), "1.1.2.1" to setOf("8443"), "1.1.3.1" to setOf("8443"), "1.1.4.1" to setOf("8443")),
        )
        val wait = com.github.kr328.clash.service.custom.ProxyIpPortPlan.HOLD_MS
        val first = ProxyIpSourcePlanner.buildPlan(rule, text("443"), pool, manual = false, now = 1_000L)
        check(first.ports == mapOf("US" to "443") && first.rule.pendingPort == "8443" && first.rule.pendingPortSince == 1_000L, "a move nothing forces starts waiting")
        check(first.result.contains("端口 8443 候选更多，约 10 分钟后仍是它时再换") && first.portChange.isEmpty(), "the waiting run says how long")
        val waiting = ProxyIpSourcePlanner.buildPlan(first.rule, text("443"), pool, manual = false, now = 1_000L + wait / 2)
        check(waiting.ports == mapOf("US" to "443") && waiting.rule.pendingPortSince == 1_000L && waiting.result.contains("约 5 分钟后"), "a later run keeps waiting and keeps the start time")
        val second = ProxyIpSourcePlanner.buildPlan(first.rule, text("443"), pool, manual = false, now = 1_000L + wait)
        check(second.ports == mapOf("US" to "8443") && second.rule.pendingPort.isEmpty() && second.rule.pendingPortSince == 0L && second.portChange == "端口 443→8443", "the wish that lasted long enough moves the port")
        check(second.rule.lastWrittenIps["US"] == listOf("1.1.2.1", "1.1.3.1"), "after the move the IPs come from the new port")
        val manual = ProxyIpSourcePlanner.buildPlan(first.rule, text("443"), pool, manual = true, now = 2_000L)
        check(manual.ports == mapOf("US" to "8443") && manual.rule.pendingPort.isEmpty() && manual.rule.pendingPortSince == 0L, "a manual run moves at once and clears the wish")
        check(first.portSpread == "US 8443×3、443×1；本次用 443", "the plan carries the port spread for the preview")

        val both = portRule(listOf("US", "JP"))
        val skippedPool = portCandidates(
            mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("2.2.2.1")),
            mapOf("1.1.1.1" to setOf("8443"), "2.2.2.1" to setOf("443"), "2.2.2.3" to setOf("443", "8443")),
        )
        val withOld = both.copy(lastWrittenIps = mapOf("JP" to listOf("2.2.2.1", "2.2.2.3")))
        val skipped = ProxyIpSourcePlanner.buildPlan(withOld, text("443"), skippedPool, manual = true)
        check(skipped.ports == mapOf("US" to "8443") && skipped.result.contains("JP：端口 443 与已处理国家不同，已跳过"), "a country with no candidate on the settled port is skipped")
        check(skipped.result.contains("JP：旧 IP 不在新端口 8443 上，已不写入 1 个"), "its old IP that is not on the new port is not written")
        check(skipped.rule.lastWrittenIps["JP"] == listOf("2.2.2.3") && skipped.text.contains("2.2.2.3") && !skipped.text.contains("2.2.2.1"), "only the old IP listed on the new port stays")
        val stays = ProxyIpSourcePlanner.buildPlan(withOld, text("8443"), skippedPool, manual = true)
        check(stays.rule.lastWrittenIps["JP"] == listOf("2.2.2.1", "2.2.2.3") && !stays.result.contains("已不写入"), "while the port stays the skipped country keeps its old IPs")
    }

    /** #180: several countries share the one port of the target node. */
    private fun portTests() {
        val rule = ProxyIpSourceRule(
            sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Hosts,
            nodeCountries = mapOf("old.example" to setOf("US", "JP")), hostsDomain = "old.example", applyPort = true,
        )
        // US: 1.1.1.1 is on 8443 and listed first, the two others are on 443; JP lists its 8443 IP first.
        val pool = portCandidates(
            mapOf("US" to listOf("1.1.1.1", "1.1.1.2", "1.1.1.3"), "JP" to listOf("2.2.2.2", "2.2.2.1")),
            mapOf(
                "1.1.1.1" to setOf("8443"), "1.1.1.2" to setOf("443"), "1.1.1.3" to setOf("443"),
                "2.2.2.2" to setOf("8443"), "2.2.2.1" to setOf("443"),
            ),
        )
        val auto = ProxyIpSourcePlanner.buildPlan(rule, text("443"), pool, manual = false)
        check(auto.ports == mapOf("US" to "443", "JP" to "443") && !auto.result.contains("已跳过"), "automatic run: both countries stay on the node's current port")
        check(auto.rule.lastWrittenIps["US"] == listOf("1.1.1.2") && auto.rule.lastWrittenIps["JP"] == listOf("2.2.2.1"), "automatic run: each country picks its IPs on the shared port")
        check(auto.portChange.isEmpty(), "no port change is reported when the port stays")
        val manual = ProxyIpSourcePlanner.buildPlan(rule, text("443"), pool, manual = true)
        check(manual.ports == mapOf("US" to "443", "JP" to "443") && !manual.result.contains("已跳过"), "manual run: the second country follows the port the first one settled")
        val onlyNew = portCandidates(
            mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("2.2.2.2")),
            mapOf("1.1.1.1" to setOf("8443"), "2.2.2.2" to setOf("8443")),
        )
        val moved = ProxyIpSourcePlanner.buildPlan(rule, text("443"), onlyNew, manual = false)
        check(moved.ports == mapOf("US" to "8443", "JP" to "8443") && moved.text.contains("port: 8443"), "the port moves when no candidate is left on the current one")
        check(moved.portChange == "端口 443→8443" && moved.result.contains("端口 443→8443"), "a port change is named in the result")
    }

    fun run() {
        val hostsRule = ProxyIpSourceRule(
            sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Hosts,
            nodeCountries = mapOf("old.example" to setOf("US")), hostsDomain = "old.example",
        )
        val hostsText = "hosts:\n  old.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"
        val pool = candidates(mapOf("US" to listOf("9.9.9.9")))

        val first = ProxyIpSourcePlanner.buildPlan(hostsRule, hostsText, pool, manual = false)
        check(first.text.contains("9.9.9.9") && first.text != hostsText, "hosts plan writes the country IP")
        check(first.rule.lastWrittenIps["US"] == listOf("9.9.9.9"), "hosts plan records the written IPs")

        val second = ProxyIpSourcePlanner.buildPlan(first.rule, first.text, pool, manual = false)
        check(second.rule.lastWrittenIps["US"] == listOf("9.9.9.9"), "automatic rerun keeps the previous IP while it is in the pool")
        check(second.result == "应用完成，IP 无变化", "automatic rerun reports no change")

        val noPick = ProxyIpSourcePlanner.buildPlan(hostsRule.copy(nodeCountries = emptyMap(), selectedCountries = listOf("US")), hostsText, pool, manual = false)
        check(noPick.text == hostsText && noPick.result == "跟随的节点没有选择国家，请到国家 IP 页点它那一行选择", "a followed node without countries is not updated, and the result says which step is missing; the rule's selectedCountries are no fallback")
        val noKey = ProxyIpSourcePlanner.buildPlan(hostsRule.copy(hostsDomain = ""), hostsText, pool, manual = false)
        check(noKey.text == hostsText && noKey.result == "跟随的节点没有选择国家，请到国家 IP 页点它那一行选择", "the countries are looked up first: a blank followed name has none")
        val serverNone = ProxyIpSourcePlanner.buildPlan(
            ProxyIpSourceRule(sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Server, serverNodeNames = listOf("n1")),
            "proxies:\n  - name: n1\n    server: 1.1.1.1\n", pool, manual = false,
        )
        check(serverNone.result == "没有选择国家", "server mode keeps the short message")

        val serverRule = ProxyIpSourceRule(
            sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Server,
            selectedCountries = listOf("US"), serverNodeNames = listOf("n1"), serverNodeCountries = mapOf("n1" to "US"),
        )
        val serverText = "proxies:\n  - name: n1\n    type: ss\n    server: 1.1.1.1\n    port: 443\n"
        val server = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("8.8.8.8"))), manual = false)
        check(server.text.contains("server: 8.8.8.8") && !server.text.contains("1.1.1.1"), "server plan replaces the node server")
        check(server.rule.originalServers["n1"] == "1.1.1.1", "server plan keeps the original server value")
        check(server.rule.lastWrittenIps["n1"] == listOf("8.8.8.8"), "server plan records the written IP per node")

        val serverPool = candidates(mapOf("US" to listOf("1.1.1.1", "8.8.8.8", "7.7.7.7")))
        val serverAuto = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, serverPool, manual = false)
        check(serverAuto.text == serverText, "automatic server run keeps an IP that is still in the pool")
        val serverManual = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, serverPool, manual = true)
        check(serverManual.text.contains("server: 8.8.8.8"), "manual server run rotates to the next IP of the pool")
        val serverSingle = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("1.1.1.1"))), manual = true)
        check(serverSingle.result.contains("US 只有 1 个候选，无法轮换"), "manual server run says when there is nothing to rotate")
        check(
            !ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("1.1.1.1"))), manual = false)
                .result.contains("无法轮换"),
            "automatic run does not mention rotation",
        )

        val hostsManual = ProxyIpSourcePlanner.buildPlan(hostsRule, hostsText, pool, manual = true)
        check(hostsManual.result.contains("US 只有 1 个候选，无法轮换"), "manual hosts run says when the pool is not larger than the count")
        check(!first.result.contains("无法轮换"), "automatic hosts run does not mention rotation")

        val hostsTwo = hostsRule.copy(countPerCountry = 2)
        val shortAuto = ProxyIpSourcePlanner.buildPlan(hostsTwo, hostsText, pool, manual = false)
        check(shortAuto.result.contains("US 只有 1 个候选，已写入 1 个"), "hosts run with too few candidates says how many exist and were written")
        check(!shortAuto.result.contains("保留原值") && !shortAuto.result.contains("数量不足"), "hosts shortage no longer talks about kept values")
        val shortServer = ProxyIpSourcePlanner.buildPlan(
            serverRule.copy(serverNodeNames = listOf("n1", "n2"), serverNodeCountries = mapOf("n1" to "US", "n2" to "US")),
            serverText + "  - name: n2\n    type: ss\n    server: 2.2.2.2\n    port: 443\n",
            candidates(mapOf("US" to listOf("8.8.8.8"))), manual = false,
        )
        check(shortServer.result.contains("IP 数量不足 1 个，未匹配项保留原值"), "server mode keeps its own shortage text (unmatched nodes really keep the old server)")

        val v6 = ProxyIpSourcePlanner.buildPlan(hostsRule, hostsText, candidates(mapOf("US" to listOf("9.9.9.9"))).copy(ipv6Count = 2), manual = false)
        check(!v6.result.contains("IPv6"), "IPv6 nodes are not mentioned while IPv4 candidates exist")
        val v6None = ProxyIpSourcePlanner.buildPlan(hostsRule, hostsText, candidates(mapOf("US" to emptyList<String>())).copy(ipv6Count = 2), manual = false)
        check(v6None.result.contains("2 个 IPv6 节点未纳入 IPv4 应用"), "IPv6 nodes are mentioned when a country has no IPv4 candidate")

        var scans = 0
        val sharedScan = { scans++; ProxyServerScanner.scan(serverText) }
        val withScan = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("8.8.8.8"))), manual = false, targetScan = sharedScan)
        check(withScan.text == server.text && scans == 1, "server plan with the caller's scan gives the same text and uses that scan")
        val portRule = hostsRule.copy(applyPort = true)
        val noScan = ProxyIpSourcePlanner.buildPlan(portRule, hostsText, pool, manual = false)
        val withHostsScan = ProxyIpSourcePlanner.buildPlan(portRule, hostsText, pool, manual = false) { ProxyServerScanner.scan(hostsText) }
        check(withHostsScan.text == noScan.text && withHostsScan.result == noScan.result, "port-aware hosts plan is the same with the caller's scan")
        val backedPool = candidates(mapOf("US" to listOf("8.8.8.8"))).copy(backupUsed = mapOf("US" to "JP"))
        val backed = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, backedPool, manual = false)
        check(backed.rule.lastBackups == mapOf("US" to "JP") && backed.rule.lastBackupNodes == mapOf("n1" to "JP"), "server plan marks the written node that stands on a backup")
        val own = ProxyIpSourcePlanner.buildPlan(backed.rule, backed.text, candidates(mapOf("US" to listOf("8.8.8.8"))), manual = false)
        check(own.rule.lastBackups.isEmpty() && own.rule.lastBackupNodes.isEmpty(), "own IPs again drops the country and the node mark")
        val hostsBacked = ProxyIpSourcePlanner.buildPlan(hostsRule, hostsText, candidates(mapOf("US" to listOf("9.9.9.9"))).copy(backupUsed = mapOf("US" to "JP")), manual = false)
        check(hostsBacked.rule.lastBackups == mapOf("US" to "JP") && hostsBacked.rule.lastBackupNodes.isEmpty(), "hosts mode keeps its country mark and has no node marks")
        val unusable = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("8.8.8.8"))).copy(backupMissing = listOf("JP"), backupNoIp = listOf("SG")), manual = false)
        check(unusable.result.contains("备用 JP 在订阅中已不存在；备用 SG 没有可用 IP"), "the result names a backup that cannot stand in")
        portTests()
        holdTests()
        reachScopeTests()
    }

    /** #180: the pre-apply reachability check tests only what the plan writes, not the older countries / nodes the table still holds. */
    private fun reachScopeTests() {
        val hostsText = "hosts:\n  old.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"
        val hostsRule = ProxyIpSourceRule(
            sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Hosts,
            nodeCountries = mapOf("old.example" to setOf("JP")), hostsDomain = "old.example",
            lastWrittenIps = mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("5.5.5.5")),
        )
        val pool = candidates(mapOf("JP" to listOf("5.5.5.5", "6.6.6.6", "7.7.7.7"), "US" to listOf("1.1.1.1")))
        val manual = ProxyIpSourcePlanner.buildPlan(hostsRule.copy(countPerCountry = 3), hostsText, pool, manual = true)
        check(manual.reachTargets.keys == setOf("JP"), "hosts: the check covers the selected country only, not an older one in the table")
        check(manual.rule.lastWrittenIps.containsKey("US"), "hosts: the older country stays in the table for a switch back")
        val two = ProxyIpSourcePlanner.buildPlan(hostsRule.copy(nodeCountries = mapOf("old.example" to setOf("JP", "US"))), hostsText, pool, manual = true)
        check(two.reachTargets.keys == setOf("JP", "US"), "hosts: every selected country is covered")
        val none = ProxyIpSourcePlanner.buildPlan(hostsRule.copy(nodeCountries = emptyMap()), hostsText, pool, manual = true)
        check(none.reachTargets.isEmpty(), "hosts: a plan that writes nothing has nothing to test")

        val serverText = "proxies:\n  - name: n1\n    type: ss\n    server: 1.1.1.1\n    port: 443\n"
        val serverRule = ProxyIpSourceRule(
            sourceUuid = "src", targetUuid = "tgt", mode = ProxyIpSourceRule.Mode.Server,
            selectedCountries = listOf("US"), serverNodeNames = listOf("n1"), serverNodeCountries = mapOf("n1" to "US"),
            lastWrittenIps = mapOf("n1" to listOf("1.1.1.1"), "gone" to listOf("6.6.6.6")),
        )
        val server = ProxyIpSourcePlanner.buildPlan(serverRule, serverText, candidates(mapOf("US" to listOf("8.8.8.8"))), manual = true)
        check(server.reachTargets == mapOf("n1" to listOf("8.8.8.8")), "server: the check covers the node being written, not a node left in the table")
    }
}
