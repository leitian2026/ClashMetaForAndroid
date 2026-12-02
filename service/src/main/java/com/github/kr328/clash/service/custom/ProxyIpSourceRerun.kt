package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.util.importedDir
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** #180: event-triggered reruns of rules marked by [ProxyIpRerunMark]. Cheap checks run on the caller's thread. */
object ProxyIpSourceRerun {
    fun onTargetReleasedAsync(context: Context, targetUuid: UUID) {
        if (ProxyIpSourceApplier.applyingTargetUuid == targetUuid) return
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val app = context.applicationContext
        val marked = runCatching { ProxyIpSourceStore.read(app, targetUuid)?.pendingRerun }.getOrNull()
        if (marked != ProxyIpRerunMark.TARGET) return
        thread(name = "custom-proxy-ip-target-released") {
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.read(app, targetUuid)
                            ?.takeIf { it.pendingRerun == ProxyIpRerunMark.TARGET }
                            ?.let { runOnce(app, it) }
                    }
                }
            }
        }
    }

    private val selectionTickets = ProxyIpSelectionTickets()
    private val selectionInFlight = AtomicInteger()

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
        // With another selection thread queued or running, the stored node may be about to change: no shortcut then.
        if (selectionInFlight.get() == 0 && !ProxyIpFollowIndex.mayAct(app, groupName, selectedName)) return
        selectionInFlight.incrementAndGet()
        thread(name = "custom-proxy-ip-selection") {
            try {
                synchronized(ProxyIpSourceApplier.applyLock) {
                    runCatching { runBlocking { followSelection(app, groupName, selectedName, ticket) } }
                }
            } finally {
                selectionInFlight.decrementAndGet()
            }
        }
    }

    /**
     * Selections restored by the core loading a profile (or written while the service was stopped, e.g. by the carrier
     * switch) never pass through [onProxySelectionChanged]; hand them to the automatic targets once after the load.
     * No tickets: this is a one-shot batch, and the rules are re-read after the lock is taken.
     */
    fun onSelectionsRestoredAsync(context: Context, profileUuid: UUID) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context)) return
        val app = context.applicationContext
        if (ProxyIpFollowIndex.entries(app).isEmpty()) return
        thread(name = "custom-proxy-ip-selection-restored") {
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        SelectionDao().querySelections(profileUuid).forEach {
                            followSelection(app, it.proxy, it.selected, null)
                        }
                    }
                }
            }
        }
    }

    private suspend fun followSelection(app: Context, groupName: String, selectedName: String, ticket: Long?) {
        val coreLoaded = CoreLoadedState.isLoaded
        ProxyIpSourceStore.list(app).filter {
            it.mode == ProxyIpSourceRule.Mode.Hosts && it.hostsAutoTarget
        }.forEach { rule ->
            if (!ProxyIpSelectionGate.groupMatches(rule.followGroup, groupName)) return@forEach
            if (ticket != null && !selectionTickets.isLatest(ticket, groupName, rule.followGroup)) return@forEach
            val action = ProxyIpSelectionGate.decide(rule.hostsDomain, rule.pendingRerun, selectedName) {
                targetHasNode(app, rule, selectedName)
            }
            if (action != ProxyIpSelectionGate.Action.FOLLOW) return@forEach
            val updated = rule.copy(hostsDomain = selectedName, pendingRerun = if (coreLoaded) "" else ProxyIpRerunMark.CORE)
            if (ProxyIpSourceStore.write(app, updated) && coreLoaded) {
                ProxyIpSourceApplier.applyRule(app, updated, false, retry = true)
            }
        }
    }

    /** True when [name] is a node of the rule's target config (scan reused while the file is unchanged). */
    private fun targetHasNode(app: Context, rule: ProxyIpSourceRule, name: String): Boolean {
        val file = app.importedDir.resolve(rule.targetUuid + "/config.yaml")
        if (!file.isFile || file.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return false
        val indexed = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?: return false
        return indexed.scan.nodes.any { it.name == name }
    }

    fun onCoreLoadedAsync(context: Context) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val app = context.applicationContext
        val marked = runCatching { ProxyIpSourceStore.list(app).any { it.pendingRerun == ProxyIpRerunMark.CORE } }
            .getOrDefault(false)
        if (!marked) return
        thread(name = "custom-proxy-ip-core-loaded") {
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.list(app).filter { it.pendingRerun == ProxyIpRerunMark.CORE }.forEach { rule ->
                            runOnce(app, rule)
                        }
                    }
                }
            }
        }
    }

    /** Clears the marker before running, so every failure path afterwards writes back an unmarked rule. */
    private suspend fun runOnce(context: Context, rule: ProxyIpSourceRule) {
        val cleared = rule.copy(pendingRerun = "")
        if (!ProxyIpSourceStore.write(context, cleared)) return
        ProxyIpSourceApplier.applyRule(context, cleared, false, retry = true)
    }
}
