package com.github.kr328.clash.service.custom

import android.content.Context
import android.content.Intent
import com.github.kr328.clash.common.custom.CustomIntents
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpSelection
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import com.github.kr328.clash.service.ProfileProcessor
import com.github.kr328.clash.service.custom.CoreLoadedState
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.data.Pending
import com.github.kr328.clash.service.data.PendingDao
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.pendingDir
import com.github.kr328.clash.service.util.sendBroadcastSelf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/** Applies country-matched subscription IPs after a successful subscription replacement. */
object ProxyIpSourceApplier {
    private val applyLock = Any()

    fun afterUpdateAsync(context: Context, sourceUuid: UUID) = startAsync(context, sourceUuid, false)

    fun runNowAsync(context: Context, targetUuid: UUID) = startManualAsync(context, targetUuid)

    fun saveAsync(context: Context, rule: ProxyIpSourceRule, onResult: (Boolean) -> Unit) {
        thread(name = "custom-proxy-ip-source-save") {
            synchronized(applyLock) {
                val previous = runCatching {
                    ProxyIpSourceStore.read(context, UUID.fromString(rule.targetUuid))
                }.getOrNull()
                val saved = runBlocking {
                    val restored = previous == null || previous.mode == rule.mode ||
                        restore(context.applicationContext, UUID.fromString(rule.targetUuid))
                    restored && ProxyIpSourceStore.write(context, rule)
                }
                onResult(saved)
            }
        }
    }

    fun previewAsync(context: Context, targetUuid: UUID, onResult: (String, String) -> Unit) {
        thread(name = "custom-proxy-ip-source-preview") {
            synchronized(applyLock) {
                val preview = runCatching {
                    val rule = ProxyIpSourceStore.read(context, targetUuid)
                        ?: return@runCatching "尚未保存规则" to ""
                    val sourceFile = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
                    val targetFile = context.importedDir.resolve(targetUuid.toString() + "/config.yaml")
                    if (!readableConfig(sourceFile) || !readableConfig(targetFile)) {
                        return@runCatching "来源或目标配置不存在，或超过大小限制" to ""
                    }
                    val sourceText = readText(sourceFile)
                        ?: return@runCatching "读取来源配置失败" to ""
                    val targetText = readText(targetFile)
                        ?: return@runCatching "读取目标配置失败" to ""
                    val scan = ProxyServerScanner.scan(sourceText)
                    if (!scan.hasProxiesSection) return@runCatching "来源配置没有 proxies 列表" to ""
                    val candidates = collectCandidates(scan, rule.selectedCountries.toSet())
                    val plan = buildPlan(rule, targetText, candidates)
                    val summary = if (plan.text == targetText) {
                        "预览无变更；" + plan.result
                    } else {
                        "预览结果：${plan.result}\n以下为预计应用后的完整配置。"
                    }
                    summary to if (plan.text == targetText) "" else plan.text
                }.getOrElse {
                    "预览失败：" + (it.message ?: it.javaClass.simpleName) to ""
                }
                onResult(preview.first, preview.second)
            }
        }
    }

    fun restoreAsync(context: Context, targetUuid: UUID) {
        thread(name = "custom-proxy-ip-source-restore") {
            synchronized(applyLock) {
                runBlocking { restore(context.applicationContext, targetUuid) }
            }
        }
    }

    private suspend fun restore(context: Context, targetUuid: UUID): Boolean {
        val rule = ProxyIpSourceStore.read(context, targetUuid) ?: return false
        val targetFile = context.importedDir.resolve(targetUuid.toString() + "/config.yaml")
        if (!readableConfig(targetFile)) {
            record(context, rule, "目标配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节")
            return false
        }
        val targetText = readText(targetFile) ?: run {
            record(context, rule, "读取目标配置失败")
            return false
        }
        val restore = ProxyIpSourcePlan.restore(targetText, rule)
        if (restore.error != null || restore.text == null) {
            record(context, rule, restore.error ?: "还原失败")
            return false
        }
        if (restore.text == targetText) {
            record(context, rule, "没有需要还原的内容")
            return true
        }
        val modifiedAt = targetFile.lastModified()
        val length = targetFile.length()
        var preparedByUs = false
        val applied = try {
            ProfileProcessor.applyCustom(context, targetUuid) {
                val current = context.importedDir.resolve(targetUuid.toString() + "/config.yaml")
                if (current.lastModified() != modifiedAt || current.length() != length ||
                    readText(current) != targetText
                ) return@applyCustom false
                val imported = ImportedDao().queryByUUID(targetUuid) ?: return@applyCustom false
                if (imported.type != Profile.Type.File || PendingDao().queryByUUID(targetUuid) != null) {
                    return@applyCustom false
                }
                val pendingFolder = context.pendingDir.resolve(targetUuid.toString())
                try {
                    pendingFolder.deleteRecursively()
                    context.importedDir.resolve(targetUuid.toString())
                        .copyRecursively(pendingFolder, overwrite = true)
                    PendingDao().insert(
                        Pending(
                            uuid = targetUuid,
                            name = imported.name,
                            type = imported.type,
                            source = imported.source,
                            interval = imported.interval,
                            upload = 0,
                            download = 0,
                            total = 0,
                            expire = 0,
                            ageSecretKey = imported.ageSecretKey,
                        )
                    )
                    pendingFolder.resolve("config.yaml").writeText(restore.text, Charsets.UTF_8)
                    preparedByUs = true
                    true
                } catch (_: Exception) {
                    PendingDao().remove(targetUuid)
                    pendingFolder.deleteRecursively()
                    false
                }
            }
        } catch (e: Exception) {
            if (preparedByUs) runCatching { ProfileProcessor.release(context, targetUuid) }
            record(context, rule, "核心校验失败，未还原：" + (e.message ?: e.javaClass.simpleName))
            return false
        }
        if (!applied) {
            if (preparedByUs) runCatching { ProfileProcessor.release(context, targetUuid) }
            record(context, rule, "目标配置正在编辑或已变化，本次未还原")
            return false
        }
        record(
            context,
            rule.copy(
                lastWrittenIps = emptyMap(),
                hostsOriginalEntry = "",
                originalServers = emptyMap(),
            ),
            "已还原（hosts 端口保持原值）",
        )
        return true
    }

    private fun startManualAsync(context: Context, targetUuid: UUID) {
        if (ProxyIpSourceStore.read(context, targetUuid) == null) return
        thread(name = "custom-proxy-ip-source-manual") {
            synchronized(applyLock) {
                try {
                    runBlocking { applyRule(context.applicationContext, ProxyIpSourceStore.read(context, targetUuid) ?: return@runBlocking, true) }
                } catch (_: Exception) {
                    // Manual execution is isolated from profile update failures.
                }
            }
        }
    }

    private fun startAsync(context: Context, sourceUuid: UUID, manual: Boolean) {
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return
        if (ProxyIpSourceStore.list(context).none { it.sourceUuid == sourceUuid.toString() }) return
        thread(name = "custom-proxy-ip-source") {
            synchronized(applyLock) {
                try {
                    runBlocking { applyRules(context.applicationContext, sourceUuid, manual) }
                } catch (_: Exception) {
                    // This optional operation must never turn a successful subscription update into a failure.
                }
            }
        }
    }

    private data class SourceEntry(val node: ProxyServerScanner.Node, val country: String, val domain: String?)
    private data class CandidateData(
        val ips: Map<String, List<String>>,
        val sourcePorts: Map<String, Set<String>>,
        val nodeCountries: Map<String, String>,
        val unknownCount: Int,
        val mismatchCount: Int,
        val unreadableCount: Int,
        val skippedDomains: Int,
        val failedDomains: Int,
        val incompleteCountries: Set<String>,
    )
    private data class Plan(val text: String, val rule: ProxyIpSourceRule, val result: String)

    private suspend fun applyRules(context: Context, sourceUuid: UUID, manual: Boolean) {
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return
        val rules = ProxyIpSourceStore.list(context).filter { it.sourceUuid == sourceUuid.toString() }
        if (rules.isEmpty()) return
        val sourceFile = context.importedDir.resolve(sourceUuid.toString() + "/config.yaml")
        if (!readableConfig(sourceFile)) {
            rules.forEach { record(context, it, "来源配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节") }
            return
        }
        val sourceText = readText(sourceFile)
        if (sourceText == null) {
            rules.forEach { record(context, it, "读取来源配置失败") }
            return
        }
        val sourceScan = ProxyServerScanner.scan(sourceText)
        rules.forEach { rule ->
            if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return
            applyRule(context, rule, manual, sourceText, sourceScan)
        }
    }

    private suspend fun applyRule(
        context: Context,
        rule: ProxyIpSourceRule,
        manual: Boolean,
        sharedSourceText: String? = null,
        sharedSourceScan: ProxyServerScanner.Result? = null,
    ) {
        val sourceFile = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
        if (!readableConfig(sourceFile)) {
            record(context, rule, "来源配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节")
            return
        }
        val sourceText = sharedSourceText ?: readText(sourceFile) ?: run {
            record(context, rule, "读取来源配置失败")
            return
        }
        val sourceScan = sharedSourceScan ?: ProxyServerScanner.scan(sourceText)
        if (!sourceScan.hasProxiesSection) {
            record(context, rule, "来源配置没有 proxies 列表")
            return
        }
        val candidates = collectCandidates(sourceScan, rule.selectedCountries.toSet())
        val targetUuid = try {
            UUID.fromString(rule.targetUuid)
        } catch (_: Exception) {
            record(context, rule, "目标配置 UUID 无效")
            return
        }
        val targetFile = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
        if (!readableConfig(targetFile)) {
            record(context, rule, "目标配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节")
            return
        }
        val targetText = readText(targetFile) ?: run {
            record(context, rule, "读取目标配置失败")
            return
        }
        val plan = buildPlan(rule, targetText, candidates)
        if (plan.text == targetText) {
            record(context, plan.rule, plan.result)
            return
        }

        val sourceTime = sourceFile.lastModified()
        val sourceLength = sourceFile.length()
        val targetTime = targetFile.lastModified()
        val targetLength = targetFile.length()
        var preparedByUs = false
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return
        val applied = try {
            ProfileProcessor.applyCustom(context, targetUuid) {
                if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return@applyCustom false
                val currentSource = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
                val currentTarget = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
                if (currentSource.lastModified() != sourceTime || currentSource.length() != sourceLength ||
                    currentTarget.lastModified() != targetTime || currentTarget.length() != targetLength
                ) return@applyCustom false
                if (readText(currentSource) != sourceText || readText(currentTarget) != targetText) {
                    return@applyCustom false
                }

                val imported = ImportedDao().queryByUUID(targetUuid) ?: return@applyCustom false
                if (imported.type != Profile.Type.File || PendingDao().queryByUUID(targetUuid) != null) {
                    return@applyCustom false
                }

                val pendingFolder = context.pendingDir.resolve(targetUuid.toString())
                try {
                    pendingFolder.deleteRecursively()
                    context.importedDir.resolve(targetUuid.toString())
                        .copyRecursively(pendingFolder, overwrite = true)
                    PendingDao().insert(
                        Pending(
                            uuid = targetUuid,
                            name = imported.name,
                            type = imported.type,
                            source = imported.source,
                            interval = imported.interval,
                            upload = 0,
                            download = 0,
                            total = 0,
                            expire = 0,
                            ageSecretKey = imported.ageSecretKey,
                        )
                    )
                    pendingFolder.resolve("config.yaml").writeText(plan.text, Charsets.UTF_8)
                    preparedByUs = true
                    true
                } catch (_: Exception) {
                    PendingDao().remove(targetUuid)
                    pendingFolder.deleteRecursively()
                    false
                }
            }
        } catch (e: Exception) {
            if (preparedByUs) runCatching { ProfileProcessor.release(context, targetUuid) }
            record(context, rule, "核心校验失败，保留原配置：" + (e.message ?: e.javaClass.simpleName))
            return
        }
        if (!applied) {
            if (preparedByUs) runCatching { ProfileProcessor.release(context, targetUuid) }
            record(context, rule, "目标配置正在编辑或已变化，本次跳过")
            return
        }
        record(context, plan.rule, plan.result)
    }

    private fun collectCandidates(scan: ProxyServerScanner.Result, selectedCountries: Set<String>): CandidateData {
        val entries = ArrayList<SourceEntry>()
        val domains = LinkedHashSet<String>()
        val nodeCountries = LinkedHashMap<String, String>()
        val sourcePorts = LinkedHashMap<String, LinkedHashSet<String>>()
        var unknown = 0
        var mismatch = 0
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name)
            if (country.mismatch) mismatch++
            val code = country.countryCode
            if (code == null) {
                unknown++
                return@forEach
            }
            if (code !in selectedCountries) return@forEach
            nodeCountries[node.name] = code
            val server = node.server.trim()
            val domain = server.takeIf(::isDomain)
            entries += SourceEntry(node, code, domain)
            if (domain != null) domains += domain.lowercase().trimEnd('.')
        }

        val resolved = LinkedHashMap<String, List<String>>()
        var skippedDomains = 0
        var failedDomains = 0
        val incompleteCountries = LinkedHashSet<String>()
        if (domains.isNotEmpty()) {
            if (!CoreLoadedState.isLoaded) {
                skippedDomains = domains.size
                entries.filter { it.domain != null }.forEach { incompleteCountries.add(it.country) }
            } else {
                try {
                    val request = JSONObject()
                        .put("kind", "ip")
                        .put("mode", "resolve")
                        .put("domains", domains.joinToString(" "))
                        .toString()
                    val report = IpTestReport.parse(CustomConnections.query(CustomConnections.SORT_CHECK, request))
                    report.resolved.forEach { item ->
                        resolved[item.domain.lowercase().trimEnd('.')] = item.ips.filter(::isPublicIpv4)
                    }
                    failedDomains = domains.count { resolved[it].isNullOrEmpty() }
                    entries.filter { it.domain != null && resolved[it.domain.lowercase().trimEnd('.')].isNullOrEmpty() }.forEach { incompleteCountries.add(it.country) }
                } catch (_: Exception) {
                    failedDomains = domains.size
                    entries.filter { it.domain != null }.forEach { incompleteCountries.add(it.country) }
                }
            }
        }

        val pools = LinkedHashMap<String, LinkedHashSet<String>>()
        entries.forEach { entry ->
            val values = when {
                isPublicIpv4(entry.node.server) -> listOf(entry.node.server)
                entry.domain != null -> resolved[entry.domain.lowercase().trimEnd('.')].orEmpty()
                else -> emptyList()
            }
            val pool = pools.getOrPut(entry.country) { LinkedHashSet() }
            values.forEach { ip ->
                pool.add(ip)
                entry.node.port?.takeIf { it.toIntOrNull() != null }?.let { port ->
                    sourcePorts.getOrPut(ip) { LinkedHashSet() }.add(port)
                }
            }
        }
        return CandidateData(
            pools.mapValues { it.value.toList() },
            sourcePorts.mapValues { it.value.toSet() },
            nodeCountries,
            unknown,
            mismatch,
            scan.unreadable.size,
            skippedDomains,
            failedDomains,
            incompleteCountries,
        )
    }

    private data class ServerPlan(
        val replacements: List<ProxyIpTextRewrite.Replacement>,
        val shortage: Int,
        val noCandidates: Int,
        val unknownTargets: Int,
        val unreadableTargets: Int,
        val missingTargets: Int,
    )

    private fun buildPlan(
        rule: ProxyIpSourceRule,
        targetText: String,
        candidates: CandidateData,
    ): Plan {
        val nextWritten = LinkedHashMap(rule.lastWrittenIps)
        val nextOriginal = LinkedHashMap(rule.originalServers)
        var nextHostsOriginalEntry = rule.hostsOriginalEntry
        val selectedCountries = rule.selectedCountries.distinct()
        if (selectedCountries.isEmpty()) return Plan(targetText, rule, "没有选择国家")
        val incompleteSelected = selectedCountries.filter { it in candidates.incompleteCountries }
        if (incompleteSelected.isNotEmpty()) return Plan(targetText, rule, "来源候选池不完整（" + incompleteSelected.joinToString("、") + "），保留目标原值")
        var shortage = 0
        var noCandidates = 0
        val portShortageNotes = ArrayList<String>()
        var missingTargets = 0
        var unknownTargets = 0
        var unreadableTargets = 0

        val updatedText = when (rule.mode) {
            ProxyIpSourceRule.Mode.Hosts -> {
                if (rule.hostsDomain.isBlank()) return Plan(targetText, rule, "hosts 域名为空")
                val combined = LinkedHashSet<String>()
                val targetPortNodes = if (rule.applyPort) ProxyServerScanner.scan(targetText).nodes.filter {
                    it.server.trim().equals(rule.hostsDomain.trim().trimEnd('.'), ignoreCase = true)
                } else emptyList()
                val targetPortValues = LinkedHashMap<String, String>()
                selectedCountries.forEach { country ->
                    val previous = rule.lastWrittenIps[country].orEmpty()
                    val selection = if (rule.applyPort) {
                        val decision = ProxyIpPortPlan.select(
                            previous, candidates.ips[country].orEmpty(),
                            candidates.sourcePorts, rule.countPerCountry,
                        )
                        decision.error?.let { return Plan(targetText, rule, it) }
                        decision.result
                    } else null
                    if (rule.applyPort && selection == null && candidates.ips[country].orEmpty().isNotEmpty()) {
                        return Plan(targetText, rule, "IP 来源端口无法确定，未修改")
                    }
                    val chosen = if (rule.applyPort) selection?.selected ?: previous else {
                        val normal = ProxyIpSelection.selectCountry(previous, candidates.ips[country].orEmpty(), rule.countPerCountry)
                        if (!normal.hasCandidates) {
                            noCandidates++
                            previous
                        } else {
                            shortage += normal.shortage
                            normal.selected
                        }
                    }
                    if (rule.applyPort && selection == null) noCandidates++
                    if (rule.applyPort && selection != null) {
                        if (selection.message.isNotEmpty()) portShortageNotes += selection.message
                        targetPortNodes.forEach { node ->
                            if (node.port == null || node.portStart < 0 || node.portEnd <= node.portStart) {
                                return Plan(targetText, rule, "目标节点 ${node.name} 没有可改写的 port，未修改")
                            }
                            val previousPort = targetPortValues.put(node.name, selection.port)
                            if (previousPort != null && previousPort != selection.port) {
                                return Plan(targetText, rule, "目标节点 ${node.name} 对应多个来源端口，未修改")
                            }
                        }
                    }
                    if (chosen.isNotEmpty() && (candidates.ips[country].orEmpty().isNotEmpty() || !rule.applyPort)) {
                        nextWritten[country] = chosen
                    }
                    chosen.forEach(combined::add)
                }
                val portReplacements = targetPortNodes.mapNotNull { node ->
                    val port = targetPortValues[node.name] ?: return@mapNotNull null
                    if (node.port == port) null else ProxyIpTextRewrite.Replacement(node.portStart, node.portEnd, port)
                }
                val portUpdated = ProxyIpTextRewrite.replaceServerValues(targetText, portReplacements)
                    ?: return Plan(targetText, rule, "目标 port 文本位置无效，未修改")
                if (combined.isEmpty()) portUpdated
                else {
                    val hosts = ProxyIpSourcePlan.hosts(
                        portUpdated, rule, linkedMapOf(rule.hostsDomain to combined.toList()),
                    )
                    if (hosts.duplicate) return Plan(targetText, rule, "检测到重复的 hosts 键，未修改")
                    if (hosts.badMarkers) return Plan(targetText, rule, "检测到重复或不成对的 IP 来源标记，未修改，请手动清理")
                    if (hosts.unsupported) return Plan(targetText, rule, "目标 hosts 格式不支持，未修改")
                    val rewritten = hosts.text
                        ?: return Plan(targetText, rule, "目标 hosts 格式不支持，未修改")
                    nextHostsOriginalEntry = hosts.originalEntry
                    rewritten
                }
            }
            ProxyIpSourceRule.Mode.Server -> {
                val targetScan = ProxyServerScanner.scan(targetText)
                unreadableTargets = targetScan.unreadable.size
                val selectedNames = rule.serverNodeNames.toSet()
                val targets = targetScan.nodes.filter { it.name in selectedNames }
                missingTargets = (selectedNames - targets.map { it.name }.toSet()).size
                val serverPlan = buildServerReplacements(
                    targets, selectedCountries, candidates, rule, nextWritten, nextOriginal,
                )
                shortage += serverPlan.shortage
                noCandidates += serverPlan.noCandidates
                unknownTargets = serverPlan.unknownTargets
                ProxyIpTextRewrite.replaceServerValues(targetText, serverPlan.replacements)
                    ?: return Plan(targetText, rule, "目标 server 文本位置无效，未修改")
            }
        }

        val nextRule = rule.copy(
            lastWrittenIps = nextWritten,
            hostsOriginalEntry = nextHostsOriginalEntry,
            originalServers = nextOriginal,
            lastNodeCountries = candidates.nodeCountries,
        )
        val notes = buildList {
            if (candidates.skippedDomains > 0) add("核心尚未成功载入配置，跳过 " + candidates.skippedDomains + " 个域名节点")
            if (candidates.failedDomains > 0) add(candidates.failedDomains.toString() + " 个域名未解析出可用 IPv4")
            if (candidates.unknownCount > 0) add(candidates.unknownCount.toString() + " 个节点未识别国家")
            if (candidates.mismatchCount > 0) add(candidates.mismatchCount.toString() + " 个旗帜与文字国家不一致（以旗帜为准）")
            if (candidates.unreadableCount > 0) add(candidates.unreadableCount.toString() + " 个来源节点未读取")
            if (missingTargets > 0) add(missingTargets.toString() + " 个目标节点未找到")
            if (unknownTargets > 0) add(unknownTargets.toString() + " 个目标节点未识别国家")
            if (unreadableTargets > 0) add(unreadableTargets.toString() + " 个目标节点未读取")
            if (noCandidates > 0) add(noCandidates.toString() + " 个国家没有可用新 IP，保留上次值")
            if (shortage > 0) add("IP 数量不足 " + shortage + " 个，未匹配项保留原值")
            portShortageNotes.forEach(::add)
        }
        val result = if (notes.isEmpty()) "应用完成" else "应用完成；" + notes.joinToString("；")
        return Plan(updatedText, nextRule, result)
    }

    private fun buildServerReplacements(
        targets: List<ProxyServerScanner.Node>,
        selectedCountries: List<String>,
        candidates: CandidateData,
        rule: ProxyIpSourceRule,
        written: MutableMap<String, List<String>>,
        originals: MutableMap<String, String>,
    ): ServerPlan {
        val replacements = ArrayList<ProxyIpTextRewrite.Replacement>()
        var shortage = 0
        var noCandidates = 0
        var unknownTargets = 0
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
            val pool = candidates.ips[country].orEmpty()
            if (pool.isEmpty()) noCandidates++
            val previous = group.map { node -> node.server.takeIf { it in pool } }
            val assignments = ProxyIpSelection.selectServerAssignments(previous, pool)
            shortage += assignments.count { it == null }
            group.forEachIndexed { index, node ->
                val ip = assignments[index] ?: return@forEachIndexed
                originals.putIfAbsent(node.name, node.server)
                if (node.server != ip) {
                    replacements += ProxyIpTextRewrite.Replacement(node.serverStart, node.serverEnd, ip)
                }
                written[node.name] = listOf(ip)
            }
        }
        return ServerPlan(replacements, shortage, noCandidates, unknownTargets, 0, 0)
    }

    private fun readableConfig(file: File): Boolean =
        file.isFile && file.length() > 0L && file.length() <= ConfigUpdateSnapshot.MAX_BYTES

    private fun readText(file: File): String? = try {
        file.readText(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun isDomain(value: String): Boolean {
        if (value.length !in 3..253 || value.contains(':') || value.contains('/') || value.contains(' ')) return false
        val labels = value.trimEnd('.').split('.')
        if (labels.size < 2 || labels.last().all(Char::isDigit)) return false
        return labels.all { label ->
            label.isNotEmpty() && label.length <= 63 && label.first() != '-' && label.last() != '-' &&
                label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
        }
    }

    private fun isPublicIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull()?.takeIf { number -> number in 0..255 } ?: return false }
        val a = octets[0]
        val b = octets[1]
        val c = octets[2]
        if (a == 0 || a == 10 || a == 127 || a >= 224) return false
        if (a == 100 && b in 64..127) return false
        if (a == 169 && b == 254) return false
        if (a == 172 && b in 16..31) return false
        if (a == 192 && (b == 168 || b == 0 && c in 0..2 || b == 88 && c == 99)) return false
        if (a == 198 && b in 18..19) return false
        if (a == 198 && b == 51 && c == 100) return false
        if (a == 203 && b == 0 && c == 113) return false
        return true
    }

    private fun record(context: Context, rule: ProxyIpSourceRule, result: String) {
        val previous = runCatching { ProxyIpSourceStore.read(context, UUID.fromString(rule.targetUuid)) }.getOrNull()
        ProxyIpSourceStore.write(
            context,
            rule.copy(lastAppliedAt = System.currentTimeMillis(), lastResult = result),
        )
        if (previous?.lastResult != result) context.sendBroadcastSelf(Intent(CustomIntents.ACTION_ISSUES_CHANGED))
    }
}
