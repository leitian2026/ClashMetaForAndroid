package com.github.kr328.clash.service.custom

import android.content.Context
import android.content.Intent
import com.github.kr328.clash.common.custom.CustomIntents
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import com.github.kr328.clash.service.ProfileProcessor
import com.github.kr328.clash.service.custom.CoreLoadedState
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.sendBroadcastSelf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/** Applies country-matched subscription IPs after a successful subscription replacement. */
object ProxyIpSourceApplier {
    internal val applyLock = Any() // CUSTOM #180: also taken by ProxyIpSourceRerun
    @Volatile internal var applyingTargetUuid: UUID? = null
    private const val PREVIEW_MAX_LINES = 20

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
        val automaticHosts = rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget
        val countries = if (automaticHosts) ProxyIpNodeCountries.countriesFor(rule, rule.hostsDomain) else rule.selectedCountries.toSet()
        val planningRule = if (automaticHosts) {
            val resolvedDomain = ProxyIpSourceAutoTarget.resolve(rule.hostsDomain, ProxyServerScanner.scan(targetText))
                ?: return "自动目标查不到（所选节点 server 不存在或为空）"
            ProxyIpSourceAutoTarget.planningRule(rule, resolvedDomain)
        } else rule
        val candidates = collectCandidates(scan, countries)
        val plan = ProxyIpSourcePlanner.buildPlan(planningRule, targetText, candidates, manual = false)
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
                preparedByUs = ProxyIpSourceCommit.stagePending(context, targetUuid, restore.text)
                preparedByUs
            }
        } catch (e: Exception) {
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
            record(context, rule, "核心校验失败，未还原：" + (e.message ?: e.javaClass.simpleName))
            return false
        }
        if (!applied) {
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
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

    internal suspend fun applyRule(
        context: Context,
        rule: ProxyIpSourceRule,
        manual: Boolean,
        sharedSourceText: String? = null,
        sharedSourceScan: ProxyServerScanner.Result? = null,
        retry: Boolean = false,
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
        val automaticHosts = rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget
        val effectiveCountries = if (automaticHosts) {
            ProxyIpNodeCountries.countriesFor(rule, rule.hostsDomain)
        } else rule.selectedCountries.toSet()
        val candidates = collectCandidates(sourceScan, effectiveCountries)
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
        val planningRule = if (automaticHosts) {
            val selectedNodeName = rule.hostsDomain
            val resolvedDomain = ProxyIpSourceAutoTarget.resolve(selectedNodeName, ProxyServerScanner.scan(targetText))
            if (resolvedDomain == null) {
                record(context, rule, "自动目标查不到（所选节点 server 不存在或为空），跳过")
                return
            }
            ProxyIpSourceAutoTarget.planningRule(rule, resolvedDomain)
        } else rule
        val plan = ProxyIpSourcePlanner.buildPlan(planningRule, targetText, candidates, manual, retry)
        if (plan.text == targetText) {
            record(context, ProxyIpSourceAutoTarget.keepSelected(plan.rule, rule), plan.result)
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

                preparedByUs = ProxyIpSourceCommit.stagePending(context, targetUuid, plan.text)
                preparedByUs
            }
        } catch (e: Exception) {
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
            record(context, rule, "核心校验失败，保留原配置：" + (e.message ?: e.javaClass.simpleName))
            return
        }
        if (!applied) {
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
            record(context, rule.copy(pendingRerun = ProxyIpRerunMark.afterBlocked(manual, retry)), "目标配置正在编辑或已变化，本次跳过")
            return
        }
        record(context, ProxyIpSourceAutoTarget.keepSelected(plan.rule, rule), plan.result)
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
                    // A stuck core query must not hold applyLock forever; a timeout takes the "domains unresolved" path below.
                    val answer = ProxyIpResolveGuard.runWithTimeout(
                        ProxyIpResolveGuard.TIMEOUT_MS,
                        { CustomConnections.close(CustomConnections.CANCEL_CHECK) },
                    ) { CustomConnections.query(CustomConnections.SORT_CHECK, request) } ?: error("resolve timeout")
                    val report = IpTestReport.parse(answer)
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
