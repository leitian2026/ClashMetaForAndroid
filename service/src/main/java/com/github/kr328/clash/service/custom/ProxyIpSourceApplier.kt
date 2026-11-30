package com.github.kr328.clash.service.custom

import android.content.Context
import android.content.Intent
import com.github.kr328.clash.common.custom.CustomIntents
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpSelection
import com.github.kr328.clash.common.custom.ProxyIpPoolSignature
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.service.custom.ProxyIpPortRewrite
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
    @Volatile private var applyingTargetUuid: UUID? = null
    private const val PREVIEW_MAX_LINES = 20

    fun onTargetReleasedAsync(context: Context, targetUuid: UUID) {
        if (applyingTargetUuid == targetUuid) return
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        thread(name = "custom-proxy-ip-target-released") {
            val app = context.applicationContext
            synchronized(applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.read(app, targetUuid)?.takeIf { it.pendingRerun == "target" }?.let { rule ->
                            ProxyIpSourceStore.write(app, rule.copy(pendingRerun = ""))
                            applyRule(app, rule.copy(pendingRerun = ""), false)
                        }
                    }
                }
            }
        }
    }

    fun onCoreLoadedAsync(context: Context) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        thread(name = "custom-proxy-ip-core-loaded") {
            val app = context.applicationContext
            synchronized(applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.list(app).filter { it.pendingRerun == "core" }.forEach { rule ->
                            ProxyIpSourceStore.write(app, rule.copy(pendingRerun = ""))
                            applyRule(app, rule.copy(pendingRerun = ""), false)
                        }
                    }
                }
            }
        }
    }

    fun afterUpdateAsync(context: Context, sourceUuid: UUID, updatedSourceText: String) =
        startAsync(context, sourceUuid, updatedSourceText)

    // CUSTOM #180: defer reading the updated source until the inexpensive checks pass.
    fun afterUpdateAsync(context: Context, sourceUuid: UUID, sourceReader: () -> String?) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val sourceText = sourceReader() ?: return
        startAsync(context, sourceUuid, sourceText)
    }

    // The functions below run in the :background process (see ProxyIpSourceBridge), serialised with automatic runs.

    fun saveBlocking(context: Context, rule: ProxyIpSourceRule): Boolean = synchronized(applyLock) {
        val app = context.applicationContext
        val targetUuid = runCatching { UUID.fromString(rule.targetUuid) }.getOrNull()
        if (targetUuid == null) false else runBlocking {
            val previous = runCatching { ProxyIpSourceStore.read(app, targetUuid) }.getOrNull()
            val restored = previous == null || previous.mode == rule.mode || restore(app, targetUuid)
            restored && ProxyIpSourceStore.write(app, rule.copy(pendingRerun = ""))
        }
    }

    fun previewBlocking(context: Context, targetUuid: UUID): String = synchronized(applyLock) {
        runCatching { previewSummary(context.applicationContext, targetUuid) }
            .getOrElse { "预览失败：" + (it.message ?: it.javaClass.simpleName) }
    }

    fun runNowBlocking(context: Context, targetUuid: UUID): String = synchronized(applyLock) {
        val app = context.applicationContext
        val rule = ProxyIpSourceStore.read(app, targetUuid)
        if (rule == null) "尚未保存规则" else {
            try {
                runBlocking { applyRule(app, rule, true) }
            } catch (e: Exception) {
                record(app, rule, "执行失败：" + (e.message ?: e.javaClass.simpleName))
            }
            ProxyIpSourceStore.read(app, targetUuid)?.lastResult.orEmpty()
        }
    }

    fun restoreBlocking(context: Context, targetUuid: UUID): String = synchronized(applyLock) {
        val app = context.applicationContext
        runBlocking { restore(app, targetUuid) }
        ProxyIpSourceStore.read(app, targetUuid)?.lastResult ?: "没有规则"
    }

    fun deleteRuleBlocking(context: Context, targetUuid: UUID, restoreFirst: Boolean): Boolean = synchronized(applyLock) {
        val app = context.applicationContext
        val ok = !restoreFirst || runBlocking { restore(app, targetUuid) } ||
            ProxyIpSourceStore.read(app, targetUuid) == null
        if (ok) ProxyIpSourceStore.delete(app, targetUuid)
        ok
    }

    /** Summary only: which target gets which values. The full config is never shown or sent anywhere. */
    private fun previewSummary(context: Context, targetUuid: UUID): String {
        val rule = ProxyIpSourceStore.read(context, targetUuid) ?: return "尚未保存规则"
        val sourceFile = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
        val targetFile = context.importedDir.resolve(targetUuid.toString() + "/config.yaml")
        if (!readableConfig(sourceFile) || !readableConfig(targetFile)) return "来源或目标配置不存在，或超过大小限制"
        val sourceText = readText(sourceFile) ?: return "读取来源配置失败"
        val targetText = readText(targetFile) ?: return "读取目标配置失败"
        val scan = ProxyServerScanner.scan(sourceText)
        if (!scan.hasProxiesSection) return "来源配置没有 proxies 列表"
        val candidates = collectCandidates(scan, rule.selectedCountries.toSet())
        val plan = buildPlan(rule, targetText, candidates, manual = false)
        if (plan.text == targetText) return "预览无变更；" + plan.result
        return buildString {
            append("预览结果：").append(plan.result)
            plan.changes.take(PREVIEW_MAX_LINES).forEach { append('\n').append(it) }
            if (plan.changes.size > PREVIEW_MAX_LINES) {
                append("\n…等 ").append(plan.changes.size).append(" 项")
            }
        }
    }

    private suspend fun releaseWithoutRetry(context: Context, targetUuid: UUID): Boolean {
        applyingTargetUuid = targetUuid
        return try {
            ProfileProcessor.release(context, targetUuid)
        } finally {
            applyingTargetUuid = null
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
            ProxyIpSourceCommit.applyCustom(context, targetUuid) {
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
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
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

    private fun startAsync(context: Context, sourceUuid: UUID, updatedSourceText: String) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context)) return
        if (!ProxyIpSourceStore.hasAnyRule(context)) return // file names only; most subscriptions have no rule
        thread(name = "custom-proxy-ip-source") {
            synchronized(applyLock) {
                try {
                    runBlocking { applyRules(context.applicationContext, sourceUuid, false, updatedSourceText) }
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
        val unknownNames: List<String>,
        val mismatchCount: Int,
        val unreadableCount: Int,
        val skippedDomains: Int,
        val failedDomains: Int,
        val ipv6Count: Int,
        val incompleteCountries: Set<String>,
    )
    private data class Plan(
        val text: String,
        val rule: ProxyIpSourceRule,
        val result: String,
        val changes: List<String> = emptyList(),
    )

    private suspend fun applyRules(
        context: Context, sourceUuid: UUID, manual: Boolean, updatedSourceText: String,
    ) {
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return
        val rules = ProxyIpSourceStore.list(context).filter { it.sourceUuid == sourceUuid.toString() }
        if (rules.isEmpty()) return
        val sourceFile = context.importedDir.resolve(sourceUuid.toString() + "/config.yaml")
        if (!readableConfig(sourceFile)) {
            rules.forEach { record(context, it, "来源配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节") }
            return
        }
        // Use the exact source snapshot committed by the subscription update, avoiding a detached
        // task re-reading a different file version.
        val sourceText = updatedSourceText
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
        val plan = buildPlan(rule, targetText, candidates, manual)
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
            ProxyIpSourceCommit.applyCustom(context, targetUuid) {
                if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) return@applyCustom false
                val currentSource = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
                val currentTarget = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
                if (currentSource.lastModified() != sourceTime || currentSource.length() != sourceLength ||
                    currentTarget.lastModified() != targetTime || currentTarget.length() != targetLength
                ) return@applyCustom false
                // Source snapshot is guarded by mtime + length; full text verification remains for target.
                if (readText(currentTarget) != targetText) return@applyCustom false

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
            record(context, rule.copy(pendingRerun = if (manual) "" else "target"), "目标配置正在编辑或已变化，本次跳过")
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
        val unknownNames = ArrayList<String>()
        var mismatch = 0
        var ipv6Count = 0
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name)
            if (country.mismatch) mismatch++
            val code = country.countryCode
            if (code == null) {
                unknown++
                unknownNames += node.name
                return@forEach
            }
            if (code !in selectedCountries) return@forEach
            nodeCountries[node.name] = code
            val server = node.server.trim()
            if (server.contains(':') && !isDomain(server)) ipv6Count++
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
            unknownNames,
            mismatch,
            scan.unreadable.size,
            skippedDomains,
            failedDomains,
            ipv6Count,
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
        val keptIncomplete: Int = 0,
        val changes: List<String> = emptyList(),
    )

    private fun buildPlan(
        rule: ProxyIpSourceRule,
        targetText: String,
        candidates: CandidateData,
        manual: Boolean,
    ): Plan {
        val nextWritten = LinkedHashMap(rule.lastWrittenIps)
        val nextOriginal = LinkedHashMap(rule.originalServers)
        val nextPoolSignatures = LinkedHashMap(rule.lastPoolSignatures)
        var nextHostsOriginalEntry = rule.hostsOriginalEntry
        val selectedCountries = rule.selectedCountries.distinct()
        if (selectedCountries.isEmpty()) return Plan(targetText, rule, "没有选择国家")
        var shortage = 0
        var keptIncomplete = 0
        val changes = ArrayList<String>()
        var noCandidates = 0
        val portShortageNotes = ArrayList<String>()
        var missingTargets = 0
        var unknownTargets = 0
        var unreadableTargets = 0

        val updatedText = when (rule.mode) {
            ProxyIpSourceRule.Mode.Hosts -> {
                if (rule.hostsDomain.isBlank()) return Plan(targetText, rule, "hosts 域名为空")
                val combined = LinkedHashSet<String>()
                val targetPortScan = if (rule.applyPort) ProxyServerScanner.scan(targetText) else null
                val targetPortNodes = targetPortScan?.nodes.orEmpty().filter {
                    it.server.trim().equals(rule.hostsDomain.trim().trimEnd('.'), ignoreCase = true)
                }
                targetPortScan?.unreadable?.forEach {
                    portShortageNotes += "目标节点第${it.line}行无法读取：${it.reason}，已跳过"
                }
                val targetPortValues = LinkedHashMap<String, String>()
                selectedCountries.forEach { country ->
                    val previous = rule.lastWrittenIps[country].orEmpty()
                    if (country in candidates.incompleteCountries && previous.isNotEmpty()) {
                        // Some domain nodes of this country could not be resolved: the pool is incomplete,
                        // so keep what was written last time instead of switching on partial data.
                        keptIncomplete++
                        previous.forEach(combined::add)
                        return@forEach
                    }
                    val selection = if (rule.applyPort) {
                        val portPoolSignature = poolSignature(country, candidates, true)
                        val keepPrevious = ProxyIpPoolSignature.shouldKeepPrevious(
                            manual, previous, candidates.ips[country].orEmpty(),
                            rule.lastPoolSignatures[country], portPoolSignature,
                        )
                        val decision = ProxyIpPortPlan.select(
                            previous, candidates.ips[country].orEmpty(),
                            candidates.sourcePorts, rule.countPerCountry, keepPrevious = keepPrevious,
                        )
                        decision.error?.let {
                            portShortageNotes += "$country：$it，已跳过"
                            previous.forEach(combined::add)
                            return@forEach
                        }
                        decision.result
                    } else null
                    if (rule.applyPort && selection == null && candidates.ips[country].orEmpty().isNotEmpty()) {
                        return Plan(targetText, rule, "IP 来源端口无法确定，未修改")
                    }
                    val chosen = if (rule.applyPort) selection?.selected ?: previous else {
                        val poolSignature = poolSignature(country, candidates, rule.applyPort)
                        val keepPrevious = ProxyIpPoolSignature.shouldKeepPrevious(
                            manual, previous, candidates.ips[country].orEmpty(),
                            rule.lastPoolSignatures[country], poolSignature,
                        )
                        val normal = ProxyIpSelection.selectCountry(
                            previous, candidates.ips[country].orEmpty(), rule.countPerCountry,
                            keepPrevious = keepPrevious,
                        )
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
                        val conflict = targetPortNodes.any { node ->
                            targetPortValues[node.name]?.let { it != selection.port } == true
                        }
                        if (conflict) {
                            portShortageNotes += "$country：端口 ${selection.port} 与已处理国家不同，已跳过"
                            previous.forEach(combined::add)
                            return@forEach
                        }
                        if (selection.message.isNotEmpty()) portShortageNotes += selection.message
                        targetPortNodes.forEach { node -> targetPortValues[node.name] = selection.port }
                    }
                    if (chosen.isNotEmpty() && (candidates.ips[country].orEmpty().isNotEmpty() || !rule.applyPort)) {
                        nextWritten[country] = chosen
                        nextPoolSignatures[country] = poolSignature(country, candidates, rule.applyPort)
                    }
                    chosen.forEach(combined::add)
                }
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
                keptIncomplete += serverPlan.keptIncomplete
                changes += serverPlan.changes
                ProxyIpTextRewrite.replaceServerValues(targetText, serverPlan.replacements)
                    ?: return Plan(targetText, rule, "目标 server 文本位置无效，未修改")
            }
        }

        val nextRule = rule.copy(
            lastWrittenIps = nextWritten,
            lastPoolSignatures = nextPoolSignatures,
            pendingRerun = if (manual) "" else if (candidates.skippedDomains > 0) "core" else rule.pendingRerun,
            hostsOriginalEntry = nextHostsOriginalEntry,
            originalServers = nextOriginal,
            lastNodeCountries = candidates.nodeCountries,
        )
        val result = planResult(
            rule, candidates, missingTargets, unknownTargets, unreadableTargets,
            noCandidates, shortage, keptIncomplete, portShortageNotes,
        )
        return Plan(updatedText, nextRule, result, changes)
    }

    private fun poolSignature(country: String, candidates: CandidateData, applyPort: Boolean): String {
        return ProxyIpPoolSignature.create(candidates.ips[country].orEmpty(), candidates.sourcePorts, applyPort)
    }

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
    ): String {
        val notes = buildList {
            if (candidates.skippedDomains > 0) add("核心尚未成功载入配置，跳过 " + candidates.skippedDomains + " 个域名节点")
            if (candidates.failedDomains > 0) add(candidates.failedDomains.toString() + " 个域名未解析出可用 IPv4")
            if (candidates.ipv6Count > 0) add(candidates.ipv6Count.toString() + " 个 IPv6 节点未纳入 IPv4 应用")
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
        val result = if (notes.isEmpty()) "应用完成" else "应用完成；" + notes.joinToString("；")
        return result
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
        var keptIncomplete = 0
        val changes = ArrayList<String>()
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
                return@forEach
            }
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
                    changes += "${node.name}: ${node.server} → $ip"
                }
                written[node.name] = listOf(ip)
            }
        }
        return ServerPlan(replacements, shortage, noCandidates, unknownTargets, 0, 0, keptIncomplete, changes)
    }

    private fun nameList(names: List<String>): String =
        names.take(3).joinToString("、") + if (names.size > 3) " 等" else ""

    private fun unknownNote(candidates: CandidateData): String =
        candidates.unknownCount.toString() + " 个节点未识别国家（" + nameList(candidates.unknownNames) + "）"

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
        val targetUuid = runCatching { UUID.fromString(rule.targetUuid) }.getOrNull() ?: return
        val previous = runCatching { ProxyIpSourceStore.read(context, targetUuid) }.getOrNull()
        val next = rule.copy(lastResult = result)
        val stateChanged = previous != null && rule.copy(lastAppliedAt = previous.lastAppliedAt, lastResult = previous.lastResult) != previous
        if (previous != null && !ProxyIpSourceRecordPolicy.shouldWrite(previous.lastAppliedAt, previous.lastResult, result, stateChanged)) return
        val resultChanged = previous?.lastResult != result
        if (ProxyIpSourceStore.write(context, next.copy(lastAppliedAt = System.currentTimeMillis())) && resultChanged) {
            context.sendBroadcastSelf(Intent(CustomIntents.ACTION_ISSUES_CHANGED))
        }
    }
}
