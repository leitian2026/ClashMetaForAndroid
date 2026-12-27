package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSelection
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.common.custom.ProxyServerScanner

internal data class CandidateData(
    val ips: Map<String, List<String>>,
    val sourcePorts: Map<String, Set<String>>,
    val nodeCountries: Map<String, String>,
    val unknownCount: Int,
    val unknownNames: List<String>,
    val mismatchCount: Int,
    val unreadableCount: Int,
    val skippedDomains: Int,
    val failedDomains: Int,
    val ipv6Count: Int,
    val incompleteCountries: Set<String>,
    /** CUSTOM #180: selected country -> the backup country whose IPs stand in for it (see ProxyIpBackupFill). */
    val backupUsed: Map<String, String> = emptyMap(),
    /** CUSTOM #180: configured backups the source no longer has at all / has but without any usable IP (reported in the result). */
    val backupMissing: List<String> = emptyList(),
    val backupNoIp: List<String> = emptyList(),
)

internal data class Plan(
    val text: String,
    val rule: ProxyIpSourceRule,
    val result: String,
    val changes: List<String> = emptyList(),
    /** CUSTOM #180: the port written per key (country) when ports are applied too; the reachability check tests with it. */
    val ports: Map<String, String> = emptyMap(),
    /** CUSTOM #180: "端口 443→8443" when this plan moves the target nodes to another port, else empty (see [ProxyIpResultText.portChange]). */
    val portChange: String = "",
    /** #180: "US 443×5、8443×2；本次用 443" for the preview; empty when ports are not applied. */
    val portSpread: String = "",
    /** CUSTOM #180: the keys (country in hosts mode, node name in server mode) this plan really writes IPs for. */
    val plannedKeys: Set<String> = emptySet(),
    /** CUSTOM #180: key -> the source country its IPs come from, where that differs (the test limit counts per source). */
    val reachGroups: Map<String, String> = emptyMap(),
) {
    /** CUSTOM #180: what the reachability check tests: the IPs of [plannedKeys] only, not the older countries or nodes the table still remembers. */
    val reachTargets: Map<String, List<String>> get() = rule.lastWrittenIps.filterKeys { it in plannedKeys }
}

/** #180: pure planning of what a rule writes into the target text; moved out of ProxyIpSourceApplier unchanged. */
internal object ProxyIpSourcePlanner {
    private data class ServerPlan(
        val replacements: List<ProxyIpTextRewrite.Replacement>,
        val shortage: Int,
        val noCandidates: Int,
        val unknownTargets: Int,
        val unreadableTargets: Int,
        val missingTargets: Int,
        val keptIncomplete: Int = 0,
        val changes: List<String> = emptyList(),
        val rotationNotes: List<String> = emptyList(),
        val nodeCountries: Map<String, String> = emptyMap(), // CUSTOM #180: target node -> country, for the backup mark of a written node
        val writtenKeys: Set<String> = emptySet(), // CUSTOM #180: the nodes this plan assigned an IP to
    )

    fun buildPlan(
        rule: ProxyIpSourceRule,
        targetText: String,
        candidates: CandidateData,
        manual: Boolean,
        retry: Boolean = false,
        now: Long = System.currentTimeMillis(), // #180: the clock a held port change is measured with
        targetScan: (() -> ProxyServerScanner.Result)? = null, // CUSTOM #180: the caller's cached scan of exactly targetText
    ): Plan {
        val nextWritten = LinkedHashMap(rule.lastWrittenIps)
        val nextOriginal = LinkedHashMap(rule.originalServers)
        var nextHostsOriginalEntry = rule.hostsOriginalEntry
        val keyPorts = LinkedHashMap<String, String>(); val plannedKeys = LinkedHashSet<String>() // CUSTOM #180: country -> the port its IPs are written with; keys this plan writes IPs for (see Plan.reachTargets)
        val selectedCountries = (if (rule.mode == ProxyIpSourceRule.Mode.Hosts)
            ProxyIpNodeCountries.countriesFor(rule, rule.hostsDomain).toList() else rule.selectedCountries).distinct()
        if (selectedCountries.isEmpty()) return Plan(targetText, rule, if (rule.mode == ProxyIpSourceRule.Mode.Hosts) "跟随的节点没有选择国家，请到国家 IP 页点它那一行选择" else "没有选择国家")
        var shortage = 0
        var keptIncomplete = 0
        val changes = ArrayList<String>()
        var noCandidates = 0
        val portShortageNotes = ArrayList<String>()
        val hostsShortageNotes = ArrayList<String>()
        val rotationNotes = ArrayList<String>()
        var missingTargets = 0
        var unknownTargets = 0
        var unreadableTargets = 0
        var portChange = ""
        var nextPendingPort = rule.pendingPort
        var nextPendingSince = rule.pendingPortSince
        var portSpread = ""
        var serverNodeCountries: Map<String, String> = emptyMap() // CUSTOM #180: server mode: target node -> country

        val updatedText = when (rule.mode) {
            ProxyIpSourceRule.Mode.Hosts -> {
                if (rule.hostsDomain.isBlank()) return Plan(targetText, rule, "自动目标域名查不到，跳过")
                val parts = HostsParts()
                val setup = portSetup(rule, targetText, targetScan, candidates, selectedCountries, manual, now, portShortageNotes)
                val targetPortNodes = setup.nodes
                val currentPort = setup.currentPort
                val sharedPort = setup.sharedPort
                nextPendingPort = setup.pending
                nextPendingSince = setup.since
                val targetPortValues = LinkedHashMap<String, String>()
                selectedCountries.forEach { country ->
                    val previous = rule.lastWrittenIps[country].orEmpty()
                    if (country in candidates.incompleteCountries && previous.isNotEmpty()) {
                        // Some domain nodes of this country could not be resolved: the pool is incomplete,
                        // so keep what was written last time instead of switching on partial data.
                        keptIncomplete++
                        parts.skip(country, previous); if (rule.reachCheck) plannedKeys += country // CUSTOM #180: kept IPs are tested too
                        return@forEach
                    }
                    val selection = if (rule.applyPort) {
                        val decision = ProxyIpPortPlan.select(
                            previous, candidates.ips[country].orEmpty(),
                            candidates.sourcePorts, rule.countPerCountry, keepPrevious = !manual,
                            fixedPort = sharedPort ?: keyPorts.values.firstOrNull(), previousPort = currentPort,
                        )
                        decision.error?.let {
                            portShortageNotes += "$country：$it，已跳过"
                            parts.skip(country, previous)
                            return@forEach
                        }
                        decision.result
                    } else null
                    if (rule.applyPort && selection == null && candidates.ips[country].orEmpty().isNotEmpty()) {
                        return Plan(targetText, rule, "IP 来源端口无法确定，未修改")
                    }
                    val chosen = if (rule.applyPort) selection?.selected ?: previous else {
                        val plain = plainChoice(country, previous, candidates.ips[country].orEmpty(), rule.countPerCountry, manual, hostsShortageNotes, rotationNotes)
                        if (plain.noCandidates) noCandidates++
                        plain.ips
                    }
                    if (rule.applyPort && selection == null) noCandidates++
                    if (rule.applyPort && selection != null) {
                        val conflict = targetPortNodes.any { node ->
                            targetPortValues[node.name]?.let { it != selection.port } == true
                        }
                        if (conflict) {
                            portShortageNotes += "$country：端口 ${selection.port} 与已处理国家不同，已跳过"
                            parts.skip(country, previous)
                            return@forEach
                        }
                        if (selection.message.isNotEmpty()) portShortageNotes += selection.message
                        targetPortNodes.forEach { node -> targetPortValues[node.name] = selection.port }; keyPorts[country] = selection.port
                    }
                    if (chosen.isNotEmpty() && (candidates.ips[country].orEmpty().isNotEmpty() || !rule.applyPort)) {
                        nextWritten[country] = chosen; plannedKeys += country // CUSTOM #180
                    }
                    parts.add(country, chosen)
                }
                val finalPort = keyPorts.values.firstOrNull()
                val combined = settle(parts, rule, candidates, currentPort, finalPort, nextWritten, portShortageNotes)
                portChange = ProxyIpResultText.portChange(currentPort, finalPort)
                if (rule.applyPort) portSpread = ProxyIpPortPlan.spread(selectedCountries.map { it to candidates.ips[it].orEmpty() }, candidates.sourcePorts, finalPort)
                if (portChange.isNotEmpty()) portShortageNotes += portChange
                val portPlan = ProxyIpPortRewrite.apply(targetText, targetPortNodes, targetPortValues)
                if (portPlan.error != null) return Plan(targetText, rule, portPlan.error)
                changes += portPlan.changes
                val portUpdated = portPlan.text ?: return Plan(targetText, rule, "目标 port 文本位置无效，未修改")
                if (combined.isEmpty()) portUpdated
                else {
                    changes += "hosts ${rule.hostsDomain} ← " + combined.joinToString(", ")
                    val hosts = ProxyIpSourcePlan.hosts(
                        portUpdated, rule, linkedMapOf(rule.hostsDomain to combined.toList()),
                    )
                    if (hosts.duplicate) return Plan(targetText, rule, "检测到重复的 hosts 键，未修改")
                    if (hosts.repaired) changes += "已自动清理残留的 IP 来源标记"
                    if (hosts.unsupported) return Plan(targetText, rule, "目标 hosts 格式不支持，未修改")
                    val rewritten = hosts.text
                        ?: return Plan(targetText, rule, "目标 hosts 格式不支持，未修改")
                    nextHostsOriginalEntry = hosts.originalEntry
                    rewritten
                }
            }
            ProxyIpSourceRule.Mode.Server -> {
                val serverPlan = serverPlan(rule, targetText, targetScan, selectedCountries, candidates, nextWritten, nextOriginal, manual)
                serverNodeCountries = serverPlan.nodeCountries
                unreadableTargets = serverPlan.unreadableTargets
                missingTargets = serverPlan.missingTargets
                shortage += serverPlan.shortage
                noCandidates += serverPlan.noCandidates
                unknownTargets = serverPlan.unknownTargets
                keptIncomplete += serverPlan.keptIncomplete; plannedKeys += serverPlan.writtenKeys // CUSTOM #180
                changes += serverPlan.changes
                rotationNotes += serverPlan.rotationNotes
                ProxyIpTextRewrite.replaceServerValues(targetText, serverPlan.replacements)
                    ?: return Plan(targetText, rule, "目标 server 文本位置无效，未修改")
            }
        }

        val nextBackups = ProxyIpBackup.next(rule.lastBackups, selectedCountries, candidates.ips, candidates.incompleteCountries, candidates.backupUsed) // CUSTOM #180
        val nextRule = rule.copy(
            lastWrittenIps = nextWritten,
            pendingRerun = ProxyIpRerunMark.afterPlan(manual, retry, candidates.skippedDomains),
            hostsOriginalEntry = nextHostsOriginalEntry,
            originalServers = nextOriginal,
            lastNodeCountries = candidates.nodeCountries,
            pendingPort = nextPendingPort,
            pendingPortSince = nextPendingSince,
            lastBackups = nextBackups,
            // CUSTOM #180: server mode writes per node, so the mark names the nodes that stand on a backup; hosts mode has none
            lastBackupNodes = if (rule.mode == ProxyIpSourceRule.Mode.Server) ProxyIpBackup.nodeMarks(serverNodeCountries, nextBackups, nextWritten.keys) else emptyMap(),
        )
        val changed = nextWritten.count { (key, ips) -> rule.lastWrittenIps[key] != ips }
        val result = planResult(
            rule, candidates, missingTargets, unknownTargets, unreadableTargets,
            noCandidates, shortage, keptIncomplete, portShortageNotes + hostsShortageNotes + rotationNotes, changed,
        )
        return Plan(updatedText, nextRule, result, changes, keyPorts, portChange, portSpread, plannedKeys, reachGroups(rule, serverNodeCountries, candidates.backupUsed))
    }

    /** CUSTOM #180: see [Plan.reachGroups]. */
    private fun reachGroups(rule: ProxyIpSourceRule, serverNodeCountries: Map<String, String>, backups: Map<String, String>): Map<String, String> =
        if (rule.mode == ProxyIpSourceRule.Mode.Server) serverNodeCountries.mapValues { (_, country) -> backups[country] ?: country }
        else backups

    private fun planResult(
        rule: ProxyIpSourceRule,
        candidates: CandidateData,
        missingTargets: Int,
        unknownTargets: Int,
        unreadableTargets: Int,
        noCandidates: Int,
        shortage: Int,
        keptIncomplete: Int,
        portShortageNotes: List<String>,
        changed: Int,
    ): String {
        val notes = buildList {
            if (candidates.skippedDomains > 0) add("核心未载入配置或网络不可用，跳过 " + candidates.skippedDomains + " 个域名节点")
            if (candidates.backupUsed.isNotEmpty()) add(ProxyIpBackup.note(candidates.backupUsed)) // CUSTOM #180
            ProxyIpBackup.unusableNote(candidates.backupMissing, candidates.backupNoIp).takeIf { it.isNotEmpty() }?.let(::add) // CUSTOM #180
            if (candidates.failedDomains > 0) add(candidates.failedDomains.toString() + " 个域名未解析出可用 IPv4")
            if (candidates.ipv6Count > 0 && noCandidates > 0) add(candidates.ipv6Count.toString() + " 个 IPv6 节点未纳入 IPv4 应用")
            if (candidates.unknownCount > 0) add(unknownNote(candidates))
            val regressed = candidates.unknownNames.filter { it in rule.lastNodeCountries }
            if (regressed.isNotEmpty()) add(regressed.size.toString() + " 个节点以前能识别国家、现在认不出（" + nameList(regressed) + "）")
            if (keptIncomplete > 0) add("来源候选池不完整，" + keptIncomplete + " 个国家保留上次值")
            if (candidates.mismatchCount > 0) add(candidates.mismatchCount.toString() + " 个旗帜与文字国家不一致（以旗帜为准）")
            if (candidates.unreadableCount > 0) add(candidates.unreadableCount.toString() + " 个来源节点未读取")
            if (missingTargets > 0) add(missingTargets.toString() + " 个目标节点未找到")
            if (unknownTargets > 0) add(unknownTargets.toString() + " 个目标节点未识别国家")
            if (unreadableTargets > 0) add(unreadableTargets.toString() + " 个目标节点未读取")
            if (noCandidates > 0) add(noCandidates.toString() + " 个国家没有可用新 IP，保留上次值")
            if (shortage > 0) add("IP 数量不足 " + shortage + " 个，未匹配项保留原值")
            portShortageNotes.forEach(::add)
        }
        val head = ProxyIpResultText.head(changed, rule.mode == ProxyIpSourceRule.Mode.Hosts)
        return if (notes.isEmpty()) head else head + "；" + notes.joinToString("；")
    }

    /** Server mode (moved out of buildPlan unchanged): scans the target and plans the node replacements; also counts unreadable and missing target nodes. */
    private fun serverPlan(
        rule: ProxyIpSourceRule, targetText: String, targetScan: (() -> ProxyServerScanner.Result)?, selectedCountries: List<String>,
        candidates: CandidateData, written: MutableMap<String, List<String>>, originals: MutableMap<String, String>, manual: Boolean,
    ): ServerPlan {
        val scanned = targetScan?.invoke() ?: ProxyServerScanner.scan(targetText)
        val selectedNames = rule.serverNodeNames.toSet()
        val targets = scanned.nodes.filter { it.name in selectedNames }
        val plan = buildServerReplacements(targets, selectedCountries, candidates, rule, written, originals, manual)
        return plan.copy(unreadableTargets = scanned.unreadable.size, missingTargets = (selectedNames - targets.map { it.name }.toSet()).size)
    }

    private fun buildServerReplacements(
        targets: List<ProxyServerScanner.Node>,
        selectedCountries: List<String>,
        candidates: CandidateData,
        rule: ProxyIpSourceRule,
        written: MutableMap<String, List<String>>,
        originals: MutableMap<String, String>,
        manual: Boolean,
    ): ServerPlan {
        val replacements = ArrayList<ProxyIpTextRewrite.Replacement>()
        var shortage = 0
        var noCandidates = 0
        var unknownTargets = 0
        var keptIncomplete = 0
        val changes = ArrayList<String>()
        val rotationNotes = ArrayList<String>()
        val writtenKeys = LinkedHashSet<String>() // CUSTOM #180
        val countryByName = LinkedHashMap(rule.lastNodeCountries)
        countryByName.putAll(candidates.nodeCountries)
        val targetCountries = targets.mapNotNull { node ->
            val country = ProxyIpSourcePlan.targetCountry(
                node.name,
                rule.serverNodeCountries,
                ProxyCountryMatcher.match(node.name).countryCode,
                countryByName,
            )
            if (country == null) {
                unknownTargets++
                null
            } else node to country
        }
        selectedCountries.forEach { country ->
            val group = targetCountries.filter { it.second == country }.map { it.first }
            if (group.isEmpty()) return@forEach
            if (country in candidates.incompleteCountries && group.any { written[it.name] != null }) {
                keptIncomplete++
                if (rule.reachCheck) group.forEach { if (written[it.name] != null) writtenKeys += it.name } // CUSTOM #180: tested too
                return@forEach
            }
            val pool = candidates.ips[country].orEmpty()
            if (pool.isEmpty()) noCandidates++
            val previous = group.map { node -> node.server.takeIf { it in pool } }
            // Manual apply rotates to the next batch of the pool, like the hosts mode does.
            val assignments = ProxyIpSelection.selectServerAssignments(previous, pool, rotate = manual)
            if (manual && pool.isNotEmpty() && pool.distinct().size <= group.size) {
                rotationNotes += rotationNote(country, pool.distinct().size)
            }
            shortage += assignments.count { it == null }
            group.forEachIndexed { index, node ->
                val ip = assignments[index] ?: return@forEachIndexed
                originals.putIfAbsent(node.name, node.server)
                if (node.server != ip) {
                    replacements += ProxyIpTextRewrite.Replacement(node.serverStart, node.serverEnd, ip)
                    changes += "${node.name}: ${node.server} → $ip"
                }
                written[node.name] = listOf(ip)
                writtenKeys += node.name
            }
        }
        return ServerPlan(
            replacements, shortage, noCandidates, unknownTargets, 0, 0, keptIncomplete, changes, rotationNotes,
            targetCountries.associate { it.first.name to it.second }, // CUSTOM #180
            writtenKeys,
        )
    }

    /** Hosts mode: the IPs of every country in country order; a skipped country keeps what it wrote last time. */
    private class HostsParts {
        val parts = LinkedHashMap<String, List<String>>()
        val skipped = HashSet<String>()
        fun add(country: String, ips: List<String>) { parts[country] = ips }
        fun skip(country: String, ips: List<String>) { parts[country] = ips; skipped += country }
    }

    /**
     * The hosts IPs of all countries. When the port moves, the old IPs a skipped country keeps must also be listed on
     * the new port by the source, or they are dropped (the country then shows fewer IPs, or none, until it is planned
     * again). Nothing changes while the port stays or ports are not applied.
     */
    private fun settle(
        hostsParts: HostsParts, rule: ProxyIpSourceRule, candidates: CandidateData, currentPort: String?, finalPort: String?,
        nextWritten: MutableMap<String, List<String>>, notes: MutableList<String>,
    ): LinkedHashSet<String> {
        val combined = LinkedHashSet<String>()
        val moved = rule.applyPort && finalPort != null && finalPort != currentPort
        hostsParts.parts.forEach { (country, ips) ->
            if (!moved || country !in hostsParts.skipped) {
                combined.addAll(ips)
                return@forEach
            }
            val kept = ProxyIpPortPlan.keepOnPort(ips, candidates.sourcePorts, finalPort!!)
            if (kept.size < ips.size) {
                notes += "$country：旧 IP 不在新端口 $finalPort 上，已不写入 ${ips.size - kept.size} 个"
                if (kept.isEmpty()) nextWritten.remove(country) else nextWritten[country] = kept
            }
            combined.addAll(kept)
        }
        return combined
    }

    private class PortSetup(val nodes: List<ProxyServerScanner.Node>, val currentPort: String?, val sharedPort: String?, val pending: String, val since: Long)

    /** The target nodes of the hosts key, the port they carry now, and for an automatic run the one port all countries share (see [ProxyIpPortPlan.settlePort]). */
    private fun portSetup(
        rule: ProxyIpSourceRule, targetText: String, targetScan: (() -> ProxyServerScanner.Result)?, candidates: CandidateData,
        countries: List<String>, manual: Boolean, now: Long, notes: MutableList<String>,
    ): PortSetup {
        val scan = if (rule.applyPort) targetScan?.invoke() ?: ProxyServerScanner.scan(targetText) else null
        val nodes = scan?.nodes.orEmpty().filter { it.server.trim().equals(rule.hostsDomain.trim().trimEnd('.'), ignoreCase = true) }
        scan?.unreadable?.forEach { notes += "目标节点第${it.line}行无法读取：${it.reason}，已跳过" }
        val current = nodes.firstNotNullOfOrNull { it.port?.trim()?.takeIf { port -> port.isNotEmpty() } }
        if (!rule.applyPort) return PortSetup(nodes, current, null, "", 0L)
        val pools = countries.map { candidates.ips[it].orEmpty() }
        val desired = if (manual) null else ProxyIpPortPlan.sharedPort(pools, candidates.sourcePorts, rule.countPerCountry, current)
        val onCurrent = current != null && ProxyIpPortPlan.hasCandidateOn(pools, candidates.sourcePorts, current)
        val hold = ProxyIpPortPlan.settlePort(desired, current, onCurrent, rule.pendingPort, rule.pendingPortSince, now, manual)
        if (desired != null && hold.port != desired) notes += "端口 $desired 候选更多，约 ${(hold.waitMs + 59_999L) / 60_000L} 分钟后仍是它时再换"
        return PortSetup(nodes, current, hold.port, hold.pending, hold.since)
    }

    private class PlainChoice(val ips: List<String>, val noCandidates: Boolean)

    /** Hosts mode without ports (moved out of buildPlan unchanged): automatic runs keep the previous IPs still in the pool and only replace vanished ones. */
    private fun plainChoice(
        country: String, previous: List<String>, pool: List<String>, count: Int, manual: Boolean,
        hostsShortageNotes: MutableList<String>, rotationNotes: MutableList<String>,
    ): PlainChoice {
        val normal = ProxyIpSelection.selectCountry(previous, pool, count, keepPrevious = !manual)
        if (!normal.hasCandidates) return PlainChoice(previous, true)
        if (normal.shortage > 0) hostsShortageNotes += ProxyIpResultText.hostsShortage(country, normal.selected.size)
        val poolSize = pool.distinct().size
        if (manual && poolSize <= count.coerceAtLeast(1)) rotationNotes += rotationNote(country, poolSize)
        return PlainChoice(normal.selected, false)
    }

    private fun rotationNote(country: String, poolSize: Int): String = "$country 只有 $poolSize 个候选，无法轮换"

    private fun nameList(names: List<String>): String =
        names.take(3).joinToString("、") + if (names.size > 3) " 等" else ""

    private fun unknownNote(candidates: CandidateData): String =
        candidates.unknownCount.toString() + " 个节点未识别国家（" + nameList(candidates.unknownNames) + "）"
}
