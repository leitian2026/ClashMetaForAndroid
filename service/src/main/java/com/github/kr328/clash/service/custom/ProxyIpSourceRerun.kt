package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.concurrent.thread

/**
 * #180: event-triggered reruns of rules marked by [ProxyIpRerunMark]. Cheap checks run on the caller's thread; the
 * core is asked to resolve domains before the apply lock is taken (see [ProxyIpPreResolver]).
 */
object ProxyIpSourceRerun {
    fun onTargetReleasedAsync(context: Context, targetUuid: UUID) {
        if (ProxyIpSourceApplier.applyingTargetUuid == targetUuid) return
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val app = context.applicationContext
        val latest = ProxyIpSourceStore.latestBySource(app, ServiceStore(app).activeProfile?.toString())
        val marked = runCatching { ProxyIpSourceStore.read(app, targetUuid) }.getOrNull()
            ?.takeIf { it.pendingRerun == ProxyIpRerunMark.TARGET && latest[it.sourceUuid]?.targetUuid == it.targetUuid }
            ?: return
        thread(name = "custom-proxy-ip-target-released") {
            val pre = ProxyIpPreResolver.forRule(app, marked)
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        val latestNow = ProxyIpSourceStore.latestBySource(app, ServiceStore(app).activeProfile?.toString())
                        ProxyIpSourceStore.read(app, targetUuid)
                            ?.takeIf {
                                it.pendingRerun == ProxyIpRerunMark.TARGET &&
                                    latestNow[it.sourceUuid]?.targetUuid == it.targetUuid
                            }
                            ?.let { runOnce(app, it, pre) }
                    }
                }
            }
        }
    }

    private val selectionTickets = ProxyIpSelectionTickets()
    private val selectionWorker = ProxyIpSelectionWorker() // CUSTOM #180: one worker thread; a newer event of a group drops the queued older one

    /**
     * Selection-event entry: follows the chosen node for automatic hosts rules and reruns. Everything runs on one
     * background thread under the apply lock; a newer event of the same scope that queued behind this one supersedes
     * it, and the rules are re-read after the lock is taken, so an old snapshot can never overwrite a newer selection.
     * [groupName] is the proxy group the node was chosen in; a rule with a followGroup ignores other groups.
     */
    fun onProxySelectionChanged(context: Context, groupName: String, selectedName: String) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context)) return
        val app = context.applicationContext
        // The ticket is taken even when the pre-check below ends the event, so it still supersedes older queued events.
        val ticket = selectionTickets.next(groupName)
        // With another selection event queued or running, the stored node may be about to change: no shortcut then.
        if (selectionWorker.inFlight.get() == 0 && !ProxyIpFollowIndex.mayAct(app, groupName, selectedName)) return
        // CUSTOM #180: debounce. Quick successive node switches only act on the last one: the worker waits before it runs a
        // task and drops a queued older task of the same group; an older event of another group finds a newer ticket
        // after the wait and neither resolves nor writes anything (see ProxyIpSelectionTickets).
        selectionWorker.submit(groupName) {
            val pre = runCatching { preResolveFollow(app, groupName, selectedName, ticket) }
                .getOrDefault(ProxyIpPreResolved.NONE)
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching { runBlocking { followSelection(app, groupName, selectedName, ticket, pre) } }
            }
        }
    }

    /**
     * Selections restored by the core loading a profile (or written while the service was stopped, e.g. by the carrier
     * switch) never pass through [onProxySelectionChanged]; hand them to the automatic targets once after the load.
     * A followed group without any stored selection keeps the config's default node, which no event reports either:
     * the core is asked for its current node once per such group (never polled). No tickets: this is a one-shot batch,
     * and the rules are re-read after the lock is taken.
     */
    fun onSelectionsRestoredAsync(context: Context, profileUuid: UUID) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context)) return
        val app = context.applicationContext
        val entries = ProxyIpFollowIndex.entries(app)
        if (entries.isEmpty()) return
        thread(name = "custom-proxy-ip-selection-restored") {
            runCatching {
                val restored = runBlocking { SelectionDao().querySelections(profileUuid) }.map { it.proxy to it.selected }
                val defaults = ProxyIpSelectionGate.groupsToQuery(entries, restored.map { it.first }.toSet())
                    .mapNotNull { group -> currentNode(group)?.let { group to it } }
                val all = restored + defaults
                var pre = ProxyIpPreResolved.NONE
                all.forEach { (group, node) -> pre += preResolveFollow(app, group, node, null) }
                synchronized(ProxyIpSourceApplier.applyLock) {
                    runBlocking { all.forEach { (group, node) -> followSelection(app, group, node, null, pre) } }
                }
            }
        }
    }

    /** The node the core currently uses in [group]; null for an unknown group or an empty answer. */
    private fun currentNode(group: String): String? =
        runCatching { Clash.queryGroup(group, ProxySort.Default).now }.getOrNull()?.takeIf { it.isNotBlank() }

    /** True when [rule] should switch to [selectedName] for this event (the same checks the locked step makes). */
    private fun shouldFollow(app: Context, rule: ProxyIpSourceRule, groupName: String, selectedName: String, ticket: Long?): Boolean {
        if (rule.mode != ProxyIpSourceRule.Mode.Hosts) return false
        if (!ProxyIpSelectionGate.groupMatches(rule.followGroup, groupName)) return false
        if (ticket != null && !selectionTickets.isLatest(ticket, groupName, rule.followGroup)) return false
        val action = ProxyIpSelectionGate.decide(rule.hostsDomain, rule.pendingRerun, selectedName) {
            targetHasNode(app, rule, selectedName)
        }
        return action == ProxyIpSelectionGate.Action.FOLLOW
    }

    /** The rule files of the rules this event may change; the in-memory index leaves the others unread. */
    private fun candidateRules(app: Context, groupName: String, selectedName: String): List<ProxyIpSourceRule> {
        val latest = ProxyIpSourceStore.latestBySource(app, ServiceStore(app).activeProfile?.toString())
        return ProxyIpFollowIndex.entries(app)
            .filter { ProxyIpSelectionGate.entryMayAct(it, groupName, selectedName) }
            .mapNotNull { entry -> runCatching { UUID.fromString(entry.targetUuid) }.getOrNull() }
            .mapNotNull { targetUuid -> runCatching { ProxyIpSourceStore.read(app, targetUuid) }.getOrNull() }
            .filter { latest[it.sourceUuid]?.targetUuid == it.targetUuid }
    }

    /** Resolves, before the apply lock is taken, the source domains of the node this event is about to switch to. */
    private fun preResolveFollow(app: Context, groupName: String, selectedName: String, ticket: Long?): ProxyIpPreResolved {
        if (!CoreLoadedState.isLoaded) return ProxyIpPreResolved.NONE
        var pre = ProxyIpPreResolved.NONE
        candidateRules(app, groupName, selectedName).forEach { rule ->
            if (shouldFollow(app, rule, groupName, selectedName, ticket) && !sameKey(app, rule, selectedName)) {
                pre += ProxyIpPreResolver.forRule(app, rule.copy(hostsDomain = selectedName))
            }
        }
        return pre
    }

    private suspend fun followSelection(
        app: Context, groupName: String, selectedName: String, ticket: Long?, pre: ProxyIpPreResolved,
    ) {
        val coreLoaded = CoreLoadedState.isLoaded
        candidateRules(app, groupName, selectedName).forEach { rule ->
            if (!shouldFollow(app, rule, groupName, selectedName, ticket)) return@forEach
            if (sameKey(app, rule, selectedName)) { // #180: same server and countries as the stored node: nothing to apply
                ProxyIpSourceStore.write(app, rule.copy(hostsDomain = selectedName))
                return@forEach
            }
            val updated = rule.copy(hostsDomain = selectedName, pendingRerun = if (coreLoaded) "" else ProxyIpRerunMark.CORE)
            if (ProxyIpSourceStore.write(app, updated) && coreLoaded) {
                // CUSTOM #180: offline, a run that has to skip domains is marked (retry = false) and runs when the network is back
                ProxyIpSourceApplier.applyRule(app, updated, false, retry = ProxyIpNetworkState.online, pre = pre, trigger = "切换节点")
            }
        }
    }

    /** #180: true when the chosen node has the same server and countries as the stored one (scan reused while the file is unchanged). */
    private fun sameKey(app: Context, rule: ProxyIpSourceRule, selectedName: String): Boolean {
        if (rule.pendingRerun.isNotEmpty() || rule.lastWrittenIps.isEmpty()) return false // cheap checks first
        val file = app.importedDir.resolve(rule.targetUuid + "/config.yaml")
        if (!file.isFile || file.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return false
        val scan = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }?.scan ?: return false
        return ProxyIpSelectionGate.sameKey(
            ProxyIpSourceAutoTarget.resolve(rule.hostsDomain, scan), ProxyIpSourceAutoTarget.resolve(selectedName, scan),
            ProxyIpNodeCountries.effective(rule, rule.hostsDomain, scan), ProxyIpNodeCountries.effective(rule, selectedName, scan),
            rule.pendingRerun, rule.lastWrittenIps.isNotEmpty(), rule.lastResult,
        )
    }

    /** True when [name] is a node of the rule's target config (scan reused while the file is unchanged). */
    private fun targetHasNode(app: Context, rule: ProxyIpSourceRule, name: String): Boolean {
        val file = app.importedDir.resolve(rule.targetUuid + "/config.yaml")
        if (!file.isFile || file.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return false
        val indexed = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?: return false
        return indexed.scan.nodes.any { it.name == name }
    }

    fun onCoreLoadedAsync(context: Context) = rerunCoreMarkedAsync(context, "核心加载后补应用")

    /**
     * CUSTOM #180: the network below the VPN settled on a new state. Failures are forgotten (what failed on the old
     * network may resolve on this one); when the network just came back, runs that had to skip domains run once.
     */
    fun onNetworkSettled(context: Context, restored: Boolean) {
        ProxyIpSourceCaches.resolve.clearFailures()
        ProxyIpReachCheck.failures.clear() // CUSTOM #180: another network, another answer
        // Called on the main thread: the rule files are read on a thread of their own, and only when the network came back.
        if (restored && CoreLoadedState.isLoaded) {
            thread(name = "custom-proxy-ip-network-restored") { rerunCoreMarkedAsync(context, "网络恢复后补应用") }
        }
    }

    /** CUSTOM #180: the screen turned on: runs that waited for it (the reachability check is not made on an automatic run with the screen off) are redone. */
    fun onScreenOnAsync(context: Context) {
        thread(name = "custom-proxy-ip-screen-on") { rerunCoreMarkedAsync(context, "亮屏后补应用") }
    }

    private fun rerunCoreMarkedAsync(context: Context, trigger: String) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        if (!ProxyIpNetworkState.online) return // the marks stay; the network's return runs them
        val app = context.applicationContext
        val latest = ProxyIpSourceStore.latestBySource(app, ServiceStore(app).activeProfile?.toString())
        val marked = runCatching {
            ProxyIpSourceStore.list(app).filter {
                it.pendingRerun == ProxyIpRerunMark.CORE && latest[it.sourceUuid]?.targetUuid == it.targetUuid
            }
        }.getOrDefault(emptyList())
        if (marked.isEmpty()) return
        thread(name = "custom-proxy-ip-core-loaded") {
            var pre = ProxyIpPreResolved.NONE
            marked.forEach { pre += ProxyIpPreResolver.forRule(app, it) }
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        val latestNow = ProxyIpSourceStore.latestBySource(app, ServiceStore(app).activeProfile?.toString())
                        ProxyIpSourceStore.list(app)
                            .filter {
                                it.pendingRerun == ProxyIpRerunMark.CORE &&
                                    latestNow[it.sourceUuid]?.targetUuid == it.targetUuid
                            }
                            .forEach { rule -> runOnce(app, rule, pre, trigger) }
                    }
                }
            }
        }
    }

    /** Clears the marker before running, so every failure path afterwards writes back an unmarked rule. */
    private suspend fun runOnce(context: Context, rule: ProxyIpSourceRule, pre: ProxyIpPreResolved, coreTrigger: String = "核心加载后补应用") {
        val cleared = rule.copy(pendingRerun = "")
        if (!ProxyIpSourceStore.write(context, cleared)) return
        val trigger = when (rule.pendingRerun) { // #180: for the write history
            ProxyIpRerunMark.CORE -> coreTrigger
            ProxyIpRerunMark.TARGET -> "目标配置保存后补应用"
            else -> ""
        }
        ProxyIpSourceApplier.applyRule(context, cleared, false, retry = true, pre = pre, trigger = trigger)
    }
}
