package com.github.kr328.clash.custom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.github.kr328.clash.BaseActivity
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyIpSourceTargetFollow
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.custom.ProxyIpSourceDesign
import com.github.kr328.clash.service.custom.ConfigUpdateSnapshot
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.util.UUID

/** CUSTOM #180: configure one subscription source for one local file profile. */
class ProxyIpSourceActivity : BaseActivity<ProxyIpSourceDesign>() {
    private var selectedSource: Profile? = null
    private var selectedTarget: Profile? = null
    private var selectedTargetScan: Pair<ProxyServerScanner.Result, ProxyHostsKeyScanner.Result>? = null
    private var selectedTargetRule: ProxyIpSourceRule? = null

    // CUSTOM #180: "auto" target follows the active profile; page-only state, a new page starts in auto.
    private var followActive = true
    private var lastActiveId: String? = null
    private var allSources: List<Profile> = emptyList()
    private var allTargets: List<Profile> = emptyList()
    private var recentSourceId: String? = null
    private var initialStartPending = true

    /** CUSTOM #180: target uuid to the selector group that held its nodes last time (policy: cleared only by events, see changes.md). */
    @Volatile private var autoGroupCache: Pair<String, String>? = null

    /** CUSTOM #180: only the newest "current node" refresh may show its result (older ones are cancelled / dropped). */
    private var autoNodeJob: Job? = null
    private var autoNodeSeq = 0

    private fun launchAutoNodeRefresh(profile: Profile, scan: ProxyServerScanner.Result?, rule: ProxyIpSourceRule) {
        autoNodeJob?.cancel()
        autoNodeJob = launch { refreshAutoNode(profile, scan, rule) }
    }

    /** The rule as the file holds it now (its last written IPs are shown under the result); the file is shared with :background. */
    private suspend fun ruleOf(targetUuid: String): ProxyIpSourceRule? = withContext(Dispatchers.IO) {
        runCatching { ProxyIpSourceStore.read(this@ProxyIpSourceActivity, UUID.fromString(targetUuid)) }.getOrNull()
    }
    private var sourceUpdatedAt: Long = 0L

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_TIME_TICK) {
                design?.showSourceUpdatedAt(sourceUpdatedAt)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            timeTickReceiver,
            IntentFilter(Intent.ACTION_TIME_TICK),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        refreshSourceUpdatedAt()
    }

    private fun refreshAutoNodeWhenForeground() {
        val profile = selectedTarget ?: return
        val scan = selectedTargetScan ?: return
        val rule = selectedTargetRule ?: return
        if (rule.hostsAutoTarget) launchAutoNodeRefresh(profile, scan.first, rule)
    }

    override fun onStop() {
        runCatching { unregisterReceiver(timeTickReceiver) }
        super.onStop()
    }

    private fun onSubscriptionUpdated() {
        autoGroupCache = null // a subscription update can change which group holds the nodes
        refreshSourceUpdatedAt()
    }

    private fun refreshSourceUpdatedAt() {
        val profile = selectedSource ?: return
        val config = importedDir.resolve(profile.uuid.toString()).resolve("config.yaml")
        sourceUpdatedAt = config.takeIf { it.isFile }?.lastModified() ?: 0L
        design?.showSourceUpdatedAt(sourceUpdatedAt)
    }

    override suspend fun main() {
        val all = withProfile { queryAll() }
        val sources = sourcesOf(all)
        val targets = targetsOf(all)
        allSources = sources
        allTargets = targets
        val page = ProxyIpSourceDesign(this, sources, targets)
        setContentDesign(page)
        page.showEnabled(ProxyIpSourceRemote.getEnabled(this) ?: true) // CUSTOM #180: the switch is owned by :background

        val recentRule = withContext(Dispatchers.IO) {
            ProxyIpSourceStore.mostRecentlySaved(this@ProxyIpSourceActivity)
        }
        val recentSource = recentRule?.let { saved ->
            sources.firstOrNull { it.uuid.toString() == saved.sourceUuid }
        }
        val recentTarget = recentRule?.let { saved ->
            targets.firstOrNull { it.uuid.toString() == saved.targetUuid }
        }
        recentSourceId = recentRule?.sourceUuid
        val activeId = activeProfileId()
        lastActiveId = activeId
        val activeTarget = targets.firstOrNull { it.uuid.toString() == activeId }
        page.showTargetFollowing(true, holding = activeId != null && activeTarget == null)
        if (activeTarget != null) {
            selectTarget(page, activeTarget)
        } else if (recentRule != null && recentSource != null && recentTarget != null) {
            selectedSource = recentSource
            page.showSource(recentSource, scan(recentSource))
            refreshSourceUpdatedAt()
            val target = scanTarget(recentTarget)
            page.showTarget(
                recentTarget, target?.first, recentRule, target?.second?.keys.orEmpty(),
            )
            selectedTarget = recentTarget
            selectedTargetScan = target
            selectedTargetRule = recentRule
            if (recentRule.hostsAutoTarget) refreshAutoNode(recentTarget, target?.first, recentRule)
        }

        while (isActive) {
            select<Unit> {
                events.onReceive {
                    when (it) {
                        Event.ServiceRecreated -> finish()
                        Event.ProfileUpdateCompleted -> onSubscriptionUpdated()
                        Event.ActivityStart -> when {
                            consumeInitialStart() -> Unit
                            !followActiveTarget(page, false) -> refreshAutoNodeWhenForeground() // no switch: refresh the node once
                            else -> Unit
                        }
                        Event.ProfileChanged -> followActiveTarget(page, false)
                        else -> Unit
                    }
                }
                page.requests.onReceive { request ->
                    when (request) {
                        is ProxyIpSourceDesign.Request.SetEnabled -> {
                            // The :background process stores it; show what it confirmed, or undo the tap when it did not answer.
                            page.showEnabled(
                                ProxyIpSourceRemote.setEnabled(this@ProxyIpSourceActivity, request.enabled) ?: !request.enabled,
                            )
                        }
                        is ProxyIpSourceDesign.Request.SelectSource -> {
                            selectedSource = request.profile
                            page.showSource(request.profile, scan(request.profile))
                            refreshSourceUpdatedAt()
                        }
                        is ProxyIpSourceDesign.Request.SelectTarget -> {
                            followActive = false
                            page.showTargetFollowing(false)
                            selectTarget(page, request.profile)
                        }
                        is ProxyIpSourceDesign.Request.OpenTargetPicker -> launch { openTargetPicker(page) }
                        is ProxyIpSourceDesign.Request.SelectTargetAuto -> {
                            followActive = true
                            page.showTargetFollowing(true)
                            followActiveTarget(page, true)
                        }
                        is ProxyIpSourceDesign.Request.ConfirmAutoSwitch -> selectTarget(page, request.profile)
                        is ProxyIpSourceDesign.Request.DeclineAutoSwitch -> {
                            followActive = false // keep what is on the page and stop following until "auto" is chosen again
                            page.showTargetFollowing(false)
                        }
                        is ProxyIpSourceDesign.Request.RefreshAutoNode -> {
                                            val profile = selectedTarget
                            val scan = selectedTargetScan
                            val rule = selectedTargetRule
                            if (profile != null && scan != null) {
                                launchAutoNodeRefresh(profile, scan.first, rule ?: ProxyIpSourceRule("", profile.uuid.toString(), ProxyIpSourceRule.Mode.Hosts, hostsAutoTarget = true))
                            }
                        }
                        is ProxyIpSourceDesign.Request.ChooseFollowGroup -> launch {
                            page.showFollowGroupChoices(followGroupCandidates(selectedTargetScan?.first))
                        }
                        is ProxyIpSourceDesign.Request.FollowGroupChanged -> {
                            val profile = selectedTarget
                            val scan = selectedTargetScan
                            if (profile != null && scan != null) {
                                val base = selectedTargetRule
                                    ?: ProxyIpSourceRule("", profile.uuid.toString(), ProxyIpSourceRule.Mode.Hosts, hostsAutoTarget = true)
                                launchAutoNodeRefresh(profile, scan.first, base.copy(followGroup = request.group))
                            }
                        }
                        is ProxyIpSourceDesign.Request.Preview -> launch {
                            // Runs in :background (core, locks); the page only gets a short summary back.
                            page.showPreview(
                                ProxyIpSourceRemote.preview(this@ProxyIpSourceActivity, request.rule.targetUuid),
                            )
                        }
                        is ProxyIpSourceDesign.Request.RunNow -> {
                            page.showRunStarted()
                            launch { runNowAndShow(page, request.rule.targetUuid) } // CUSTOM #180: body moved out of main() unchanged
                        }
                        is ProxyIpSourceDesign.Request.Restore -> {
                            page.showRestoreStarted()
                            launch {
                                page.showRestoreFinished(
                                    ProxyIpSourceRemote.restore(this@ProxyIpSourceActivity, request.rule.targetUuid),
                                )
                                page.showWrittenIps(ruleOf(request.rule.targetUuid))
                            }
                        }
                        is ProxyIpSourceDesign.Request.DeleteRule -> launch {
                            val deleted = ProxyIpSourceRemote.deleteRule(
                                this@ProxyIpSourceActivity, request.rule.targetUuid, request.restore,
                            )
                            if (deleted) page.showRuleDeleted() else page.showDeleteFailed()
                        }
                        is ProxyIpSourceDesign.Request.LoadIpCounts -> launch { // CUSTOM #180: one read of the caches, only when a country picker opens
                            page.showIpCounts(ProxyIpBackup.parseCounts(ProxyIpSourceRemote.ipCounts(this@ProxyIpSourceActivity, request.sourceUuid)))
                        }
                        is ProxyIpSourceDesign.Request.ResolveIpCounts -> launch { // CUSTOM #180: the picker's 解析域名 button
                            page.showIpCountsResolved(ProxyIpSourceRemote.resolveIpCounts(this@ProxyIpSourceActivity, request.sourceUuid))
                        }
                        is ProxyIpSourceDesign.Request.ClearHistory -> launch {
                            if (ProxyIpSourceRemote.clearHistory(this@ProxyIpSourceActivity, request.targetUuid)) {
                                page.showHistoryCleared()
                            } else page.showHistoryClearFailed()
                        }
                        is ProxyIpSourceDesign.Request.Save -> launch {
                            val saved = ProxyIpSourceRemote.save(this@ProxyIpSourceActivity, request.rule)
                            if (saved) page.showSaved(request.rule) else page.showSaveFailed()
                        }
                    }
                }
            }
        }
    }

    /** CUSTOM #180: moved out of main() unchanged (it made main() too long): runs the rule now and shows the result and the IPs written. */
    private suspend fun runNowAndShow(page: ProxyIpSourceDesign, targetUuid: String) {
        val result = ProxyIpSourceRemote.runNow(this@ProxyIpSourceActivity, targetUuid)
        val updatedRule = withContext(Dispatchers.IO) {
            ProxyIpSourceStore.read(this@ProxyIpSourceActivity, UUID.fromString(targetUuid))
        }
        selectedTargetRule = updatedRule
        page.showRunFinished(result, updatedRule?.lastAppliedAt ?: 0L)
        page.showWrittenIps(updatedRule)
    }

    private suspend fun activeProfileId(): String? = withProfile { queryActive() }?.uuid?.toString()

    private fun sourcesOf(all: List<Profile>) = all.filter { it.imported && !it.pending && it.type != Profile.Type.File }

    private fun targetsOf(all: List<Profile>) = all.filter { it.imported && !it.pending && it.type == Profile.Type.File }

    /** The page's own first ActivityStart is already covered by the initial load. */
    private fun consumeInitialStart(): Boolean = initialStartPending.also { initialStartPending = false }

    private suspend fun reloadProfiles(page: ProxyIpSourceDesign) {
        val all = withProfile { queryAll() }
        allSources = sourcesOf(all)
        allTargets = targetsOf(all)
        page.updateProfiles(allSources, allTargets)
        val shown = selectedTarget
        if (shown != null && allTargets.none { it.uuid == shown.uuid }) handleTargetDeleted(page) // checked once per list refresh
    }

    /**
     * CUSTOM #180: user-triggered: pinned targets also see profiles created meanwhile; a failed read keeps the old list.
     */
    private suspend fun openTargetPicker(page: ProxyIpSourceDesign) {
        try {
            try { reloadProfiles(page) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            val ruled = withContext(Dispatchers.IO) { ProxyIpSourceStore.ruleTargetIds(this@ProxyIpSourceActivity) }
            page.showTargetChoices(ruled)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            page.targetPickerFailed()
        }
    }

    /** CUSTOM #180: the shown target was deleted (its rule file went with it): follow the active local profile, else clear the page. */
    private suspend fun handleTargetDeleted(page: ProxyIpSourceDesign) {
        autoGroupCache = null
        val activeId = activeProfileId()
        val active = allTargets.firstOrNull { it.uuid.toString() == activeId }
        if (active != null) {
            followActive = true
            lastActiveId = activeId
            page.showTargetFollowing(true)
            selectTarget(page, active)
        } else {
            selectedTarget = null
            selectedTargetScan = null
            selectedTargetRule = null
            page.showTargetMissing()
        }
    }

    /**
     * CUSTOM #180: one active-profile query per page start / profile change; no polling. The lists are re-read
     * only when the active profile changed. Returns true when the page switched to another target.
     */
    private suspend fun followActiveTarget(page: ProxyIpSourceDesign, force: Boolean): Boolean {
        if (!followActive) return false
        val activeId = activeProfileId()
        if (ProxyIpSourceTargetFollow.activeChanged(activeId, lastActiveId, force)) {
            autoGroupCache = null // another configuration became active
            reloadProfiles(page)
        }
        val targetIds = allTargets.map { it.uuid.toString() }
        val next = ProxyIpSourceTargetFollow.nextTarget(
            followActive, activeId, lastActiveId, targetIds, selectedTarget?.uuid?.toString(), force,
        )
        lastActiveId = activeId
        page.showTargetFollowing(true, ProxyIpSourceTargetFollow.holding(true, activeId, targetIds))
        val profile = allTargets.firstOrNull { it.uuid.toString() == next } ?: return false
        if (page.hasUnsavedChanges()) { // ask first; the answer arrives as ConfirmAutoSwitch / DeclineAutoSwitch
            page.askDiscardForAutoSwitch(profile)
            return false
        }
        selectTarget(page, profile)
        return true
    }

    private suspend fun applySource(page: ProxyIpSourceDesign, profile: Profile) {
        selectedSource = profile
        page.showSource(profile, scan(profile))
        refreshSourceUpdatedAt()
    }

    private suspend fun selectTarget(page: ProxyIpSourceDesign, profile: Profile) {
        val rule = withContext(Dispatchers.IO) {
            ProxyIpSourceStore.read(this@ProxyIpSourceActivity, profile.uuid)
        }
        val savedSource = rule?.let { saved ->
            allSources.firstOrNull { it.uuid.toString() == saved.sourceUuid }
        }
        when {
            savedSource != null -> applySource(page, savedSource)
            selectedSource == null -> { // no rule and no subscription chosen yet: preselect the only / recent one
                val id = ProxyIpSourceTargetFollow.defaultSourceId(allSources.map { it.uuid.toString() }, recentSourceId)
                allSources.firstOrNull { it.uuid.toString() == id }?.let { applySource(page, it) }
            }
        }
        val target = scanTarget(profile)
        page.showTarget(profile, target?.first, rule, target?.second?.keys.orEmpty())
        selectedTarget = profile
        selectedTargetScan = target
        selectedTargetRule = rule
        if (rule?.hostsAutoTarget == true) refreshAutoNode(profile, target?.first, rule)
    }

    private suspend fun refreshAutoNode(
        profile: Profile,
        scan: ProxyServerScanner.Result?,
        rule: ProxyIpSourceRule,
    ) {
        val seq = ++autoNodeSeq
        val nodeName = try {
            if (scan == null || scan.nodes.isEmpty()) null else withContext(Dispatchers.IO) {
                withClash {
                    if (rule.followGroup.isNotEmpty()) {
                        // CUSTOM #180: show the node chosen in the followed group only.
                        runCatching { queryProxyGroup(rule.followGroup, ProxySort.Default) }.getOrNull()?.now
                    } else {
                        val servers = scan.nodes.map { it.name }.toSet()
                        val key = profile.uuid.toString()
                        fun holds(group: com.github.kr328.clash.core.model.ProxyGroup) =
                            ProxyIpSourceTargetFollow.groupHoldsTarget(group.type, group.proxies.asSequence().map { it.name }, servers)
                        // the remembered group is verified with one query; when it no longer fits, all groups are scanned again
                        val cached = autoGroupCache?.takeIf { it.first == key }?.second
                            ?.let { runCatching { queryProxyGroup(it, ProxySort.Default) }.getOrNull() }
                            ?.takeIf(::holds)
                        if (cached != null) cached.now else {
                            queryProxyGroupNames(true).asSequence().mapNotNull { name ->
                                runCatching { queryProxyGroup(name, ProxySort.Default) }.getOrNull()?.let { name to it }
                            }.firstOrNull { holds(it.second) }?.let { (name, group) ->
                                autoGroupCache = key to name
                                group.now
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val display = nodeName?.takeIf { it.isNotBlank() }
            ?: rule.lastResult.takeIf { it.isNotBlank() }?.let { "上次：${ProxyIpCountryText.decorate(ProxyIpResultText.shown(it))}" }
            ?: "核心未运行"
        if (seq == autoNodeSeq) design?.showAutoNode(display) // a newer refresh started meanwhile: its result wins
    }

    /** CUSTOM #180: selector groups that contain a target node, for the "follow group" choice; empty when the core is not running. */
    private suspend fun followGroupCandidates(scan: ProxyServerScanner.Result?): List<String> = try {
        if (scan == null || scan.nodes.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
            withClash {
                val servers = scan.nodes.map { it.name }.toSet()
                queryProxyGroupNames(true).filter { name ->
                    val group = runCatching { queryProxyGroup(name, ProxySort.Default) }.getOrNull()
                    group != null && ProxyIpSourceTargetFollow.groupHoldsTarget(group.type, group.proxies.asSequence().map { it.name }, servers)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun scan(profile: Profile): ProxyServerScanner.Result? = withContext(Dispatchers.IO) {
        readConfig(profile)?.let { text ->
            val scanned = ProxyServerScanner.scan(text)
            // CUSTOM #180: IPv6 literal nodes are not part of the IPv4 IP pool.
            scanned.copy(nodes = scanned.nodes.filterNot { node ->
                node.server.trim().removePrefix("[").removeSuffix("]").contains(':')
            })
        }
    }

    private suspend fun scanTarget(
        profile: Profile,
    ): Pair<ProxyServerScanner.Result, ProxyHostsKeyScanner.Result>? = withContext(Dispatchers.IO) {
        val text = readConfig(profile) ?: return@withContext null
        val scanned = ProxyServerScanner.scan(text)
        // CUSTOM #180: omit IPv6 literal server addresses from the selectable node list.
        val nodes = scanned.nodes.filterNot { node ->
            val address = node.server.trim().removePrefix("[").removeSuffix("]")
            address.contains(':')
        }
        scanned.copy(nodes = nodes) to ProxyHostsKeyScanner.scan(text)
    }

    private fun readConfig(profile: Profile): String? {
        val file = importedDir.resolve(profile.uuid.toString()).resolve("config.yaml")
        if (!file.isFile || file.length() <= 0L || file.length() > ConfigUpdateSnapshot.MAX_BYTES) return null
        return try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
