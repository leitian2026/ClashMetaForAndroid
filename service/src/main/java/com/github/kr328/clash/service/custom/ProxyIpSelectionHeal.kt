package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.service.util.importedDir

/**
 * CUSTOM #180: self-heal for an automatic hosts rule whose stored node name no longer resolves in the target config
 * (whatever the cause: a changed profile, a missed selection event, a group chosen instead of a node). Asked only after
 * such a failure, never polled: the core is queried for the followed group, nested groups are followed down to a node
 * that exists in the target config, and that name is stored. The caller reruns once with the returned rule.
 */
object ProxyIpSelectionHeal {
    /** The rule with its node name corrected and stored, or null when nothing could be corrected (the failure stands). */
    fun heal(context: Context, rule: ProxyIpSourceRule): ProxyIpSourceRule? {
        if (!CoreLoadedState.isLoaded || rule.followGroup.isBlank()) return null // no core or no group to ask: nothing to query
        val file = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
        val scan = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }?.scan ?: return null
        val found = ProxyIpHealPath.leaf(
            rule.followGroup,
            queryNow = { name -> runCatching { Clash.queryGroup(name, ProxySort.Default).now }.getOrNull() },
            isTargetNode = { name -> ProxyIpSourceAutoTarget.resolve(name, scan) != null }, // a node with a usable server only
        )
        val name = ProxyIpHealPath.healed(rule.hostsDomain, found) ?: return null
        val updated = rule.copy(hostsDomain = name)
        return if (ProxyIpSourceStore.write(context, updated)) updated else null
    }
}
