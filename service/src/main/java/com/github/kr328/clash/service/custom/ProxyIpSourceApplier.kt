package com.github.kr328.clash.service.custom

import android.content.Context
import android.content.Intent
import com.github.kr328.clash.common.custom.CustomIntents
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSelection
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceRuleSelection
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.ProfileProcessor
import com.github.kr328.clash.service.custom.CoreLoadedState
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.sendBroadcastSelf
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/** Applies country-matched subscription IPs after a successful subscription replacement. */
object ProxyIpSourceApplier {
    internal val applyLock = Any() // CUSTOM #180: also taken by ProxyIpSourceRerun
    @Volatile internal var applyingTargetUuid: UUID? = null
    private const val PREVIEW_MAX_LINES = 20
    private val handoff = ProxyIpManualHandoff() // CUSTOM #180: the last preview's resolution, used once by the next apply

    fun afterUpdateAsync(context: Context, sourceUuid: UUID, updatedSourceText: String) =
        startAsync(context, sourceUuid, updatedSourceText)

    // CUSTOM #180: defer reading the updated source until the inexpensive checks pass.
    fun afterUpdateAsync(context: Context, sourceUuid: UUID, sourceReader: () -> String?) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val sourceText = sourceReader() ?: return
        startAsync(context, sourceUuid, sourceText)
    }

    /** CUSTOM #180: keep failed subscription attempts in the same per-target history without changing the last IP-write result. */
    fun recordSubscriptionFailure(context: Context, sourceUuid: UUID, profileName: String, reason: String) =
        synchronized(applyLock) {
            val app = context.applicationContext
            ProxyIpSourceStore.list(app)
                .filter { it.sourceUuid == sourceUuid.toString() }
                .forEach { listed ->
                    val targetUuid = runCatching { UUID.fromString(listed.targetUuid) }.getOrNull() ?: return@forEach
                    val stored = ProxyIpSourceStore.read(app, targetUuid) ?: return@forEach
                    val now = System.currentTimeMillis()
                    val detail = listOf("订阅：$profileName", "失败原因：$reason")
                    val entry = com.github.kr328.clash.common.custom.ProxyIpHistoryEntry(
                        at = now,
                        trigger = "订阅更新失败",
                        node = "",
                        lines = detail,
                    )
                    val history = ProxyIpHistory.add(stored.history, entry)
                    if (ProxyIpSourceStore.write(app, stored.copy(history = history))) {
                        app.sendBroadcastSelf(Intent(CustomIntents.ACTION_ISSUES_CHANGED))
                    }
                }
        }

    // The functions below run in the :background process (see ProxyIpSourceBridge), serialised with automatic runs.

    fun saveBlocking(context: Context, rule: ProxyIpSourceRule): Boolean = synchronized(applyLock) {
        val app = context.applicationContext
        handoff.clear()
        val targetUuid = runCatching { UUID.fromString(rule.targetUuid) }.getOrNull()
        if (targetUuid == null) false else runBlocking {
            val previous = runCatching { ProxyIpSourceStore.read(app, targetUuid) }.getOrNull()
            val restored = previous == null || previous.mode == rule.mode || restore(app, targetUuid)
            val latestSavedAt = ProxyIpSourceStore.list(app)
                .filter { it.sourceUuid == rule.sourceUuid }
                .maxOfOrNull { it.targetSelectedAt } ?: 0L
            val selectedAt = maxOf(System.currentTimeMillis(), latestSavedAt + 1L)
            restored && ProxyIpSourceStore.write(
                app,
                rule.copy(
                    pendingRerun = "",
                    history = previous?.history ?: rule.history,
                    targetSelectedAt = selectedAt,
                ),
            ) // #180: preserve the page's history snapshot and update only the explicit target-save timestamp
        }
    }

    /** CUSTOM #180: empties the write history of one rule (the page's "清空"); under the apply lock so a run cannot write in between. */
    fun clearHistoryBlocking(context: Context, targetUuid: UUID): Boolean = synchronized(applyLock) {
        val app = context.applicationContext
        val rule = runCatching { ProxyIpSourceStore.read(app, targetUuid) }.getOrNull()
        rule != null && (rule.history.isEmpty() || ProxyIpSourceStore.write(app, rule.copy(history = emptyList())))
    }

    fun previewBlocking(context: Context, targetUuid: UUID): String {
        val app = context.applicationContext
        val pre = manualPreResolve(app, targetUuid) // before the lock: a slow resolve must not block other runs
        handoff.put(targetUuid.toString(), pre) // CUSTOM #180: "立即应用" right after this preview writes what it showed
        return synchronized(applyLock) {
            runCatching { previewSummary(app, targetUuid, pre) }
                .getOrElse { "预览失败：" + (it.message ?: it.javaClass.simpleName) }
        }
    }

    fun runNowBlocking(context: Context, targetUuid: UUID): String {
        val app = context.applicationContext
        val pre = try {
            handoff.take(targetUuid.toString()) ?: manualPreResolve(app, targetUuid)
        } catch (e: Exception) {
            return synchronized(applyLock) {
                val rule = ProxyIpSourceStore.read(app, targetUuid)
                if (rule != null) {
                    record(app, rule, "预处理失败：" + (e.message ?: e.javaClass.simpleName), historyAttempt = true, trigger = "手动应用")
                }
                ProxyIpSourceStore.read(app, targetUuid)?.lastResult.orEmpty()
            }
        }
        return synchronized(applyLock) {
            val rule = ProxyIpSourceStore.read(app, targetUuid)
            if (rule == null) "尚未保存规则" else {
                try {
                    runBlocking { applyRule(app, rule, true, pre = pre) }
                } catch (e: Exception) {
                    record(app, rule, "执行失败：" + (e.message ?: e.javaClass.simpleName), historyAttempt = true, trigger = "手动应用")
                }
                ProxyIpSourceStore.read(app, targetUuid)?.lastResult.orEmpty()
            }
        }
    }

    /**
     * CUSTOM #180: a manual preview / apply is a cache-invalidating event (policy B): the cache of the source is
     * cleared, then its domains are resolved here, outside [applyLock]; the locked step takes the result over.
     */
    private fun manualPreResolve(context: Context, targetUuid: UUID): ProxyIpPreResolved {
        val rule = runCatching { ProxyIpSourceStore.read(context, targetUuid) }.getOrNull() ?: return ProxyIpPreResolved.NONE
        ProxyIpResolvePersist.attach(context)
        ProxyIpSourceCaches.clearSource(rule.sourceUuid)
        ProxyIpReachCheck.failures.clear() // CUSTOM #180: the user is looking: no IP is skipped because of an earlier failure
        return ProxyIpPreResolver.forRule(context, rule, manual = true) // a manual run keeps the whole pool (rotation)
    }

    fun restoreBlocking(context: Context, targetUuid: UUID): String = synchronized(applyLock) {
        val app = context.applicationContext
        runBlocking { restore(app, targetUuid) }
        ProxyIpSourceStore.read(app, targetUuid)?.lastResult ?: "没有规则"
    }

    fun deleteRuleBlocking(context: Context, targetUuid: UUID, restoreFirst: Boolean): Boolean = synchronized(applyLock) {
        val app = context.applicationContext
        handoff.clear()
        val ok = !restoreFirst || runBlocking { restore(app, targetUuid) } ||
            ProxyIpSourceStore.read(app, targetUuid) == null
        if (ok) ProxyIpSourceStore.delete(app, targetUuid)
        ok
    }

    /**
     * Summary only: which target gets which values. It plans exactly like "apply now" (manual, rotating), so what the
     * dialog shows is what the button will write. The full config is never shown or sent anywhere.
     */
    private fun previewSummary(context: Context, targetUuid: UUID, pre: ProxyIpPreResolved): String {
        val rule = ProxyIpSourceStore.read(context, targetUuid) ?: return "尚未保存规则"
        val built = when (val result = buildPlan(context, rule, manual = true, pre = pre)) {
            is Built.Failed -> return result.message
            is Built.Ok -> result
        }
        val plan = built.plan
        val spread = if (plan.portSpread.isEmpty()) "" else "\n端口分布：" + plan.portSpread
        if (plan.text == built.targetText) return "预览无变更；" + plan.result + spread
        return buildString {
            append("预览结果（与“立即应用”一致）：").append(plan.result).append(spread)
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
                lastBackups = emptyMap(), // CUSTOM #180: nothing is written any more, so no stand-in either
                lastBackupNodes = emptyMap(),
                pendingPort = "",
                pendingPortSince = 0L,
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
            val app = context.applicationContext
            ProxyIpResolveRefresh.onSourceUpdated(app, sourceUuid, updatedSourceText) // CUSTOM #180: resolved IPs are dropped unless the node list is unchanged (and young)
            handoff.clear()
            // Resolved before the lock is taken; best effort, nothing here may fail the subscription update.
            var pre = ProxyIpPreResolved.NONE
            runCatching {
                ProxyIpSourceStore.latestForSource(app, sourceUuid, ServiceStore(app).activeProfile?.toString())?.let {
                    if (ProxyIpSourceRuleSelection.hasSelectedCountries(it)) {
                        pre += ProxyIpPreResolver.forRule(app, it)
                    }
                }
            }
            synchronized(applyLock) {
                try {
                    runBlocking { applyRules(app, sourceUuid, false, updatedSourceText, pre) }
                } catch (_: Exception) {
                    // This optional operation must never turn a successful subscription update into a failure.
                }
            }
        }
    }

    private data class SourceEntry(val node: ProxyServerScanner.Node, val country: String, val domain: String?)

    /** Everything one run needs, or the reason it cannot run; shared by preview and apply so they cannot drift apart. */
    private sealed class Built {
        class Ok(
            val plan: Plan,
            val targetText: String,
            val sourceFile: File,
            val targetFile: File,
            val targetUuid: UUID,
            val excluded: Set<String> = emptySet(), // CUSTOM #180: the IPs the reachability check dropped (named in the write history)
        ) : Built()

        /** CUSTOM #180: needsRerun = the run waits for the core / network / screen; sticky = the mark is kept even on a re-run. */
        class Failed(val message: String, val needsRerun: Boolean = false, val sticky: Boolean = false, val staleNode: Boolean = false) : Built() // CUSTOM #180: staleNode = the stored node name does not resolve in the target
    }

    private suspend fun applyRules(
        context: Context, sourceUuid: UUID, manual: Boolean, updatedSourceText: String, pre: ProxyIpPreResolved,
    ) {
        val rules = listOfNotNull(ProxyIpSourceStore.latestForSource(context, sourceUuid, ServiceStore(context).activeProfile?.toString()))
        if (rules.isEmpty()) return
        if (!ProxyIpSourceRuleSelection.hasSelectedCountries(rules.single())) {
            record(context, rules.single(), "未选择国家 IP，本次跳过", historyAttempt = true, trigger = "订阅更新")
            return
        }
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) {
            rules.forEach { record(context, it, "自动应用已关闭，本次跳过", historyAttempt = true, trigger = "订阅更新") }
            return
        }
        val sourceFile = context.importedDir.resolve(sourceUuid.toString() + "/config.yaml")
        if (!readableConfig(sourceFile)) {
            rules.forEach { record(context, it, "来源配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节", historyAttempt = true, trigger = "订阅更新") }
            return
        }
        // Use the exact source snapshot committed by the subscription update, avoiding a detached
        // task re-reading a different file version. The scan is kept for the rules below and for later selection events.
        val indexed = try {
            ProxyIpSourceCaches.scans.getForText(sourceFile, updatedSourceText, ::readText)
        } catch (e: Exception) {
            rules.forEach {
                record(context, it, "读取订阅节点失败：" + (e.message ?: e.javaClass.simpleName), historyAttempt = true, trigger = "订阅更新")
            }
            return
        }
        rules.forEach { rule ->
            val trigger = if (manual) "手动应用" else "订阅更新"
            if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) {
                record(context, rule, "自动应用已关闭，本次跳过", historyAttempt = true, trigger = trigger)
                return@forEach
            }
            try {
                applyRule(context, rule, manual, indexed, pre = pre, trigger = trigger)
            } catch (e: Exception) {
                record(context, rule, "执行失败：" + (e.message ?: e.javaClass.simpleName), historyAttempt = true, trigger = trigger)
            }
        }
    }

    /** Reads source and target, resolves the automatic target, collects candidates and plans; writes nothing. */
    private fun buildPlan(
        context: Context,
        rule: ProxyIpSourceRule,
        manual: Boolean,
        sharedIndexed: ProxyIpScanCache.Indexed? = null,
        retry: Boolean = false,
        pre: ProxyIpPreResolved = ProxyIpPreResolved.NONE,
        dryExcluded: Set<String>? = null, // CUSTOM #180: set by the reachability check's own dry runs (see reachProbe)
    ): Built {
        ProxyIpResolvePersist.attach(context) // CUSTOM #180: restores the saved resolved IPs once per process
        val sourceFile = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
        if (!readableConfig(sourceFile)) return Built.Failed("来源配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节")
        val targetUuid = runCatching { UUID.fromString(rule.targetUuid) }.getOrNull()
            ?: return Built.Failed("目标配置 UUID 无效")
        val targetFile = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
        if (!readableConfig(targetFile)) return Built.Failed("目标配置不存在或超过 " + ConfigUpdateSnapshot.MAX_BYTES + " 字节")
        // CUSTOM #180: reuse the scan of an unchanged source file (event reruns on node switch no longer re-parse it).
        val indexed = sharedIndexed ?: ProxyIpSourceCaches.scans.get(sourceFile, ::readText)
            ?: return Built.Failed("读取来源配置失败")
        if (!indexed.scan.hasProxiesSection) return Built.Failed("来源配置没有 proxies 列表")
        val targetText = readText(targetFile) ?: return Built.Failed("读取目标配置失败")
        val automaticHosts = rule.mode == ProxyIpSourceRule.Mode.Hosts
        // CUSTOM #180: one scan of exactly this target text (cached while the file is unchanged), shared with the planner.
        val targetScan = lazy { ProxyIpSourceCaches.scans.getForText(targetFile, targetText, ::readText).scan }
        // CUSTOM #180: the followed node's own countries, or those of the node it shares a server with (see ProxyIpNodeCountries).
        val countries = if (automaticHosts) ProxyIpNodeCountries.effective(rule, rule.hostsDomain, targetScan.value) else rule.selectedCountries.toSet()
        // The target is checked before any domain is resolved, so a missing target never costs a core query.
        val planningRule = if (automaticHosts) {
            val resolvedDomain = ProxyIpSourceAutoTarget.resolve(rule.hostsDomain, targetScan.value)
                ?: return Built.Failed("自动目标查不到（所选节点 server 不存在或为空），跳过", staleNode = true)
            // CUSTOM #180: an IP server cannot be a hosts key; decided before any domain is resolved, so no core query is made.
            if (ProxyIpSourceAutoTarget.isIpLiteral(resolvedDomain)) return Built.Failed(ProxyIpResultText.IP_LITERAL_SKIPPED)
            ProxyIpSourceAutoTarget.planningRule(rule, resolvedDomain, countries)
        } else rule
        val stamp = ProxyIpResolveCache.Stamp(rule.sourceUuid, sourceFile.lastModified(), sourceFile.length())
        // CUSTOM #180: the rule's reachability switch: IPs that failed the check through the node are no candidates; a run
        // without a matching check (made before the lock, see ProxyIpReachCheck) writes nothing.
        val reach = if (rule.reachCheck && dryExcluded == null) {
            pre.takeReach(ProxyIpReachResult.Key.of(rule, sourceFile, targetFile))
                ?: return Built.Failed(ProxyIpResultText.REACH_NOT_TESTED, needsRerun = true)
        } else null
        if (reach?.blocked != null) {
            return Built.Failed(
                ProxyIpReachBlocks.message(reach.blocked, reach.detail),
                needsRerun = ProxyIpReachBlocks.waits(reach.blocked), sticky = ProxyIpReachBlocks.sticky(reach.blocked),
            )
        }
        if (reach != null && reach.capped) return Built.Failed(ProxyIpResultText.reachCapped(reach.tested, reach.failed))
        val excluded: Set<String> = if (rule.reachCheck) dryExcluded ?: reach?.excluded.orEmpty() else emptySet()
        // CUSTOM #180: automatic hosts runs resolve only as many domains as the chosen IPs need (see ProxyIpStagedResolve).
        val staged = if (ProxyIpStagedResolve.eligible(rule, manual)) {
            ProxyIpSourceDomains.needs(indexed.scan, countries, indexed.matches, rule.lastWrittenIps, rule.countPerCountry, ::isPublicIpv4)
        } else null
        val first = collectCandidates(indexed.scan, countries, indexed.matches, stamp, pre, rule.targetUuid, staged).without(excluded)
        val candidates = ProxyIpBackupFill.apply(rule, countries, first) { backups -> // CUSTOM #180: backup countries are only asked for when a selected country is empty
            collectCandidates(
                indexed.scan, backups, indexed.matches, stamp, ProxyIpPreResolved.NONE, rule.targetUuid,
                if (staged != null) ProxyIpSourceDomains.needs(indexed.scan, backups, indexed.matches, emptyMap(), rule.countPerCountry, ::isPublicIpv4) else null,
            ).without(excluded)
        }
        val planned = ProxyIpSourcePlanner.buildPlan(planningRule, targetText, candidates, manual, retry) { targetScan.value }
        val plan = if (reach != null && reach.tested > 0) { // CUSTOM #180: the result says what was tested
            planned.copy(result = planned.result + "；" + ProxyIpResultText.reachNote(reach.tested, reach.failed, reach.remembered))
        } else planned
        return Built.Ok(plan, targetText, sourceFile, targetFile, targetUuid, excluded)
    }

    /** CUSTOM #180: a dry run for [ProxyIpReachCheck]: what the run would write when [excluded] IPs are no candidates; writes nothing. */
    internal fun reachProbe(
        context: Context, rule: ProxyIpSourceRule, manual: Boolean, pre: ProxyIpPreResolved, excluded: Set<String>,
    ): ProxyIpReachCheck.Probe? {
        val built = buildPlan(context, rule, manual, pre = pre, dryExcluded = excluded) as? Built.Ok ?: return null
        return ProxyIpReachCheck.Probe(
            built.plan.reachTargets, built.plan.ports, built.targetText, // CUSTOM #180: only what this plan writes, not older countries still in the table
            ProxyIpReachResult.Key.of(rule, built.sourceFile, built.targetFile),
            built.plan.reachGroups,
        )
    }

    internal suspend fun applyRule(
        context: Context,
        rule: ProxyIpSourceRule,
        manual: Boolean,
        sharedIndexed: ProxyIpScanCache.Indexed? = null,
        retry: Boolean = false,
        pre: ProxyIpPreResolved = ProxyIpPreResolved.NONE, // CUSTOM #180: resolved before the lock was taken
        trigger: String = "", // CUSTOM #180: what started this run, for the write history; empty = "手动应用" when manual
    ) {
        val built = when (val result = buildPlan(context, rule, manual, sharedIndexed, retry, pre)) {
            is Built.Failed -> {
                // CUSTOM #180: a stored node name that no longer resolves is corrected from the core once, then the run is repeated
                if (result.staleNode) ProxyIpSelectionHeal.heal(context, rule)?.let { healed ->
                    return applyRule(context, healed, manual, null, retry, ProxyIpPreResolved.NONE, "节点名失效，已校正")
                }
                // CUSTOM #180: a run that could not be tested waits for the core / network like one that skipped domains
                val marked = when {
                    !result.needsRerun -> rule
                    result.sticky && !manual -> rule.copy(pendingRerun = ProxyIpRerunMark.CORE) // the screen-on event brings the next run
                    else -> rule.copy(pendingRerun = ProxyIpRerunMark.afterPlan(manual, retry, 1))
                }
                record(context, marked, result.message, historyAttempt = true, successful = false, trigger = trigger.ifEmpty { if (manual) "手动应用" else "自动应用" })
                return
            }
            is Built.Ok -> result
        }
        val plan = built.plan
        val targetText = built.targetText
        val sourceFile = built.sourceFile
        val targetFile = built.targetFile
        val targetUuid = built.targetUuid
        if (plan.text == targetText) {
            record(context, ProxyIpSourceAutoTarget.keepSelected(plan.rule, rule), plan.result, historyAttempt = true, successful = !ProxyIpResultText.isFailure(plan.result), trigger = trigger.ifEmpty { if (manual) "手动应用" else "自动应用" })
            return
        }

        val sourceTime = sourceFile.lastModified()
        val sourceLength = sourceFile.length()
        val targetTime = targetFile.lastModified()
        val targetLength = targetFile.length()
        var preparedByUs = false
        if (!manual && !ProxyIpSourceEnabledStore.isEnabled(context)) {
            record(context, rule, "自动应用已关闭，本次跳过", historyAttempt = true, trigger = trigger.ifEmpty { "自动应用" })
            return
        }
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
            record(context, rule, "核心校验失败，保留原配置：" + (e.message ?: e.javaClass.simpleName), historyAttempt = true, trigger = trigger.ifEmpty { if (manual) "手动应用" else "自动应用" })
            return
        }
        if (!applied) {
            if (preparedByUs) runCatching { releaseWithoutRetry(context, targetUuid) }
            record(context, rule.copy(pendingRerun = ProxyIpRerunMark.afterBlocked(manual, retry)), "目标配置正在编辑或已变化，本次跳过", historyAttempt = true, trigger = trigger.ifEmpty { if (manual) "手动应用" else "自动应用" })
            return
        }
        record(
            context, ProxyIpSourceAutoTarget.keepSelected(plan.rule, rule), plan.result, applied = true,
            trigger = trigger.ifEmpty { if (manual) "手动应用" else "自动应用" },
            note = ProxyIpHistory.excludedLine(built.excluded.filterTo(LinkedHashSet()) { it.first().isDigit() }),
            portLine = plan.portChange,
            historyAttempt = true,
            successful = true,
        )
    }

    private fun collectCandidates(
        scan: ProxyServerScanner.Result,
        selectedCountries: Set<String>,
        matches: List<ProxyCountryMatcher.Match>? = null, // CUSTOM #180: precomputed per node (cached with the scan)
        stamp: ProxyIpResolveCache.Stamp? = null,
        pre: ProxyIpPreResolved = ProxyIpPreResolved.NONE,
        targetUuid: String = "",
        staged: List<ProxyIpStagedResolve.Need>? = null,
    ): CandidateData {
        val entries = ArrayList<SourceEntry>()
        val domains = ProxyIpSourceDomains.of(scan, selectedCountries, matches) // same domains the pre-resolve step asked for
        val nodeCountries = LinkedHashMap<String, String>()
        val sourcePorts = LinkedHashMap<String, LinkedHashSet<String>>()
        var unknown = 0
        val unknownNames = ArrayList<String>()
        var mismatch = 0
        var ipv6Count = 0
        scan.nodes.forEachIndexed { index, node ->
            val country = matches?.getOrNull(index) ?: ProxyCountryMatcher.match(node.name)
            if (country.mismatch) mismatch++
            val code = country.countryCode
            if (code == null) {
                unknown++
                unknownNames += node.name
                return@forEachIndexed
            }
            if (code !in selectedCountries) return@forEachIndexed
            nodeCountries[node.name] = code
            val server = node.server.trim()
            if (server.contains(':') && !isDomain(server)) ipv6Count++
            val domain = server.takeIf(::isDomain)
            entries += SourceEntry(node, code, domain)
        }

        // CUSTOM #180: a resolution made before the lock is used when it is for exactly these inputs; otherwise cached
        // domains are reused (policy B) and only the rest is asked from the core.
        // CUSTOM #180: a staged run asks the cache first (the pre-resolve step filled it), then only the domains still needed.
        val resolution = if (staged != null && stamp != null) {
            ProxyIpStagedResolve.run(staged) { ProxyIpDomainResolver.resolve(it, stamp) }
        } else pre.take(targetUuid, stamp, domains) ?: ProxyIpDomainResolver.resolve(domains, stamp)
        val resolved = resolution.resolved
        val incompleteCountries = LinkedHashSet<String>()
        entries.filter { it.domain != null && it.domain.lowercase().trimEnd('.') in resolution.unresolved }
            .forEach { incompleteCountries.add(it.country) }

        val pools = LinkedHashMap<String, LinkedHashSet<String>>()
        entries.forEach { entry ->
            val values = when {
                isPublicIpv4(entry.node.server) -> listOf(entry.node.server)
                entry.domain != null -> ProxyIpSelection.sortedIpv4(resolved[entry.domain.lowercase().trimEnd('.')].orEmpty()) // #180: a stable order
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
            resolution.skipped,
            resolution.failed,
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

    private fun isDomain(value: String): Boolean = ProxyIpSourceDomains.isDomain(value) // CUSTOM #180: moved so the pre-resolve step shares it

    internal fun isPublicIpv4(value: String): Boolean { // CUSTOM #180: also used by ProxyIpDomainResolver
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

    private fun record(
        context: Context, rule: ProxyIpSourceRule, result: String, applied: Boolean = false, trigger: String = "",
        note: String = "", // CUSTOM #180: one more history line, e.g. the IPs the reachability check dropped
        portLine: String = "", // CUSTOM #180: history line "端口 A→B" when the write changed the port
        historyAttempt: Boolean = false, // CUSTOM #180: every automatic/manual application outcome gets one history row
        successful: Boolean = false, // CUSTOM #180: a successful no-change plan is distinct from a skipped/failed attempt
    ) {
        val targetUuid = runCatching { UUID.fromString(rule.targetUuid) }.getOrNull() ?: return
        val previous = runCatching { ProxyIpSourceStore.read(context, targetUuid) }.getOrNull()
        val base = previous?.history ?: rule.history // the stored history wins: the rule passed in may have been read earlier
        val next = rule.copy(lastResult = result, history = base)
        val resultChanged = previous?.lastResult != result
        val now = System.currentTimeMillis()
        val lastAppliedAt = if (applied) now else previous?.lastAppliedAt ?: rule.lastAppliedAt
        val history = if (!historyAttempt) base else ProxyIpHistory.add(
            base,
            if (successful) {
                ProxyIpHistory.newEntry(
                    now, trigger, if (rule.mode == ProxyIpSourceRule.Mode.Hosts) rule.hostsDomain else "",
                    previous?.lastWrittenIps.orEmpty(), rule.lastWrittenIps, note, portLine,
                )
            } else {
                com.github.kr328.clash.common.custom.ProxyIpHistoryEntry(
                    at = now,
                    trigger = trigger,
                    node = if (rule.mode == ProxyIpSourceRule.Mode.Hosts) rule.hostsDomain else "",
                    lines = listOf("结果：$result"),
                )
            },
        )
        if (ProxyIpSourceStore.write(context, next.copy(lastAppliedAt = lastAppliedAt, history = history)) && (resultChanged || applied || historyAttempt)) { // CUSTOM #180: refresh the result and every new history row
            context.sendBroadcastSelf(Intent(CustomIntents.ACTION_ISSUES_CHANGED))
        }
    }
}
