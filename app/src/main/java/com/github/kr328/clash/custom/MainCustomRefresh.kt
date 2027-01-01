package com.github.kr328.clash.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.design.custom.AutoPickStatus
import com.github.kr328.clash.design.custom.IssuesDisplayState
import com.github.kr328.clash.design.MainDesign
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import java.util.UUID

// CUSTOM (CUSTOM.md #7): re-reads the current node IP for the home page. Called from MainActivity
// when the service broadcasts that the node IP in use changed (or that the node's "works / does not work"
// answer changed, CUSTOM.md #37).
suspend fun MainDesign.refreshCustom(running: Boolean) {
    val state = withClash { queryTunnelState() }

    setCustomCards(running, state)
    refreshAutoPick(running) // CUSTOM.md #185
    val issues = queryIssues(running) // CUSTOM.md #53 (not refreshIssues: an event here does not mean the active profile changed, changes.md #38)

    // CUSTOM.md #147: only mark a reachable node when the issues snapshot confirms no active problems
    if (running && state.reach > 0 && issues is IssuesDisplayState.Summary &&
        issues.identity?.hasNetworkError != true &&
        issues.snapshot?.items?.none { !it.ignored && !it.resolved } == true
    ) ConfigVerified.mark(context)
}

// CUSTOM (CUSTOM.md #53, changes.md #35): the card for problems of the running config. Asked whenever the home page is
// fetched or refreshed by an event; nothing here runs on its own. Only the core's text is asked for here; reading the
// small files, parsing, and redrawing only when an input changed are done by MainIssuesFeed (off the main thread).
suspend fun MainDesign.refreshIssues(running: Boolean): IssuesDisplayState {
    ConfigVerified.invalidate() // changes.md #38: fetch() path, the active profile / loaded config may have changed
    refreshAutoPick(running) // CUSTOM.md #185
    return queryIssues(running)
}

private suspend fun MainDesign.refreshAutoPick(running: Boolean) {
    val raw = if (running) withClash { queryCustomConnections(CustomConnections.SORT_AUTOPICK, "") } else null

    setAutoPick(raw?.let { AutoPickStatus.parse(it) })
    // CUSTOM.md #185: the same answer carries the group test warning and the groups that stopped testing (#24)
    val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
    setGroupTestOver(json?.optInt("over") ?: 0, json?.optString("names").orEmpty(), json?.optString("stopped").orEmpty())
}

// CUSTOM.md #185: only drops the warning, nothing is tested.
suspend fun MainDesign.resetGroupTestWarning() {
    withClash { queryCustomConnections(CustomConnections.SORT_RETEST, "clearover") }
    setGroupTestOver(0, "")
}

private suspend fun MainDesign.queryIssues(running: Boolean): IssuesDisplayState {
    var raw: String? = null
    var readFailed: String? = null
    if (running) {
        try {
            raw = withClash { queryCustomConnections(CustomConnections.SORT_ISSUES, "") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            readFailed = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
    }
    val issues = refreshCustomIssues(running, raw, readFailed)
    setProxyIpTarget(failedProxyIpTarget(issues))
    return issues
}

// CUSTOM #180: the profile name is asked only while the home card shows a failed rule (not cached: it can be renamed).
private suspend fun failedProxyIpTarget(issues: IssuesDisplayState): Pair<String, String>? {
    val uuid = (issues as? IssuesDisplayState.Summary)?.proxyIp?.takeIf { it.failed }?.targetUuid ?: return null
    return try {
        withProfile { queryByUUID(UUID.fromString(uuid))?.name }?.let { uuid to it }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null // the card then shows the result without a name
    }
}
