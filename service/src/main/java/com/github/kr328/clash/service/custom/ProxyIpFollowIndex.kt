package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore

/**
 * #180: in-memory view of the automatic hosts rules for the selection-event pre-check. It is rebuilt only when
 * the rule files change (name, modified time, length), so a node switch that no rule cares about costs one
 * directory listing and no parsing. Rules are also written from the app process, hence the file-based stamp.
 */
internal object ProxyIpFollowIndex {
    private var stamp = ""
    private var entries: List<ProxyIpSelectionGate.FollowEntry> = emptyList()

    @Synchronized
    fun entries(context: Context): List<ProxyIpSelectionGate.FollowEntry> {
        val now = ProxyIpSourceStore.ruleStamp(context)
        if (now.isEmpty()) {
            stamp = ""
            entries = emptyList()
            return entries
        }
        if (now != stamp) {
            // Stamp first, parse after: a write in between only causes one more rebuild next time.
            entries = ProxyIpSourceStore.list(context)
                .filter { it.mode == ProxyIpSourceRule.Mode.Hosts && it.hostsAutoTarget }
                .map { ProxyIpSelectionGate.FollowEntry(it.hostsDomain, it.followGroup, it.pendingRerun, it.targetUuid) }
            stamp = now
        }
        return entries
    }

    fun mayAct(context: Context, group: String, selectedName: String): Boolean =
        ProxyIpSelectionGate.anyMayAct(entries(context), group, selectedName)
}
