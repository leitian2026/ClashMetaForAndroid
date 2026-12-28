package com.github.kr328.clash.design.custom

import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.common.custom.ProxyIpHomeState
import com.github.kr328.clash.common.custom.UpdateGuardRecord
import com.github.kr328.clash.common.custom.NetworkIdentitySnapshot
import com.github.kr328.clash.core.custom.IssuesSnapshot
import com.github.kr328.clash.design.R
import androidx.core.content.ContextCompat

sealed class IssuesDisplayState {
    data class Summary(
        val running: Boolean,
        val snapshot: IssuesSnapshot?,
        val identity: NetworkIdentitySnapshot?,
        val proxyIp: ProxyIpHomeState?, // CUSTOM #180: what the country-IP card shows (the rule of the home card)
        val automaticEnabled: Boolean, // CUSTOM #169: the global automatic carrier-switch switch
        val updateGuard: UpdateGuardRecord?, // CUSTOM #173: newest warning that was not ignored
        val readFailed: String? = null,
    ) : IssuesDisplayState()
}

// CUSTOM (CUSTOM.md #6, #7) on the home page:
//  - GeoSite reminder: red text under the app name while an app update has replaced the user's
//    downloaded geosite.dat with the built-in one; tapping it opens the Meta feature settings
//    (where the download is). It disappears once geosite is downloaded again.
//  - Current node IP: update() returns the text appended to the subtext of the "Proxy" card
//    (" · 🇺🇸 1.2.3.4 · 🇯🇵 5.6.7.8": every address in use). Refreshed with every fetch and whenever the core reports that the node
//    IP in use changed (event, see CUSTOM.md #7). No timer, no polling.
class MainCustomCards(
    private val context: Context,
    root: View,
    private val onProxyIpEnabledChanged: (Boolean) -> Unit,
) {
    private val geoSiteNotice: TextView? = root.findViewById<TextView>(R.id.custom_geosite_notice)?.apply {
        setOnClickListener { openGeoSiteSettings() }
    }

    private val issuesCard: com.github.kr328.clash.design.view.LargeActionCard? =
        root.findViewById(R.id.custom_issues_card)

    private val proxyIpCard: com.github.kr328.clash.design.view.LargeActionCard? =
        root.findViewById(R.id.custom_proxy_ip_card)
    private var proxyIpEnabled = true
    private var proxyIpShown: ProxyIpHomeState? = null // CUSTOM #180: what the card drew last
    private var proxyIpTarget: Pair<String, String>? = null // CUSTOM #180: uuid to name of the failed rule's target profile

    fun setProxyIpEnabled(enabled: Boolean) {
        proxyIpEnabled = enabled
        proxyIpCard?.setEndSwitch(proxyIpCard.visibility == View.VISIBLE, enabled, onProxyIpEnabledChanged)
    }

    // CUSTOM #168: this card stays visible even when Clash is stopped or there are no problems.
    fun setIssues(state: IssuesDisplayState) {
        val card = issuesCard ?: return
        val summary = state as? IssuesDisplayState.Summary ?: return
        val active = summary.snapshot?.items.orEmpty().filter { !it.ignored && !it.resolved }
        val updateGuard = summary.updateGuard // CUSTOM changes.md #35: read off the main thread by MainIssuesFeed
        val identity = summary.identity
        val networkError = identity?.takeIf { it.hasNetworkError }
        val total = active.size + (if (networkError != null) 1 else 0) + (if (updateGuard != null) 1 else 0)
        val switchResult = identity?.switchResult.orEmpty()
        val automaticEnabled = summary.automaticEnabled
        val onlyMissingSwitchTarget = active.isEmpty() &&
            summary.readFailed == null &&
            identity?.error.isNullOrEmpty() &&
            identity?.switchError.isNullOrEmpty() &&
            identity?.switchMissing?.isNotEmpty() == true
        val showSwitchEntry = updateGuard == null && (
            !automaticEnabled ||
                (total == 0 && summary.readFailed == null && switchResult.isNotEmpty()) ||
                onlyMissingSwitchTarget
            )
        card.setOnClickListener {
            val target = when {
                showSwitchEntry -> "com.github.kr328.clash.custom.CarrierSwitchActivity"
                else -> "com.github.kr328.clash.custom.ErrorsActivity"
            }
            context.startActivity(Intent().setClassName(context, target))
        }
        val identityLine = identity?.takeIf { it.hasIdentity }?.let {
            context.getString(R.string.network_identity_current, NetworkIdentityText.location(it))
        }

        if (total == 0 && summary.readFailed == null) {
            card.text = context.getString(R.string.network_identity_card_current)
            val location = identity?.takeIf { it.hasIdentity }?.let { NetworkIdentityText.location(it) }
                ?: context.getString(if (identity == null) R.string.network_identity_pending else R.string.network_identity_unknown)
            card.subtext = buildList {
                add(location)
                if (!automaticEnabled) {
                    add(context.getString(R.string.carrier_switch_home_disabled))
                } else {
                    if (switchResult.isNotEmpty()) add(context.getString(R.string.carrier_switch_home_result, switchResult))
                    identity?.switchNotice?.takeIf { it.isNotEmpty() }?.let { add(it) }
                }
            }.joinToString("\n")
        } else {
            card.text = if (summary.readFailed != null && total == 0) {
                context.getString(R.string.issues_card_read_failed_title)
            } else {
                context.getString(R.string.network_identity_card_issues, total)
            }
            val lines = ArrayList<String>()
            var missingLineIndex = -1
            updateGuard?.let {
                lines += context.getString(R.string.update_guard_summary, it.oldCount, it.newCount)
            }
            if (networkError != null) {
                if (networkError.switchError.isNotEmpty()) {
                    lines += context.getString(R.string.network_identity_error_switch, networkError.switchError)
                } else if (networkError.error.isNotEmpty()) {
                    lines += NetworkIdentityText.error(context, networkError.error)
                }
                networkError.switchMissing.takeIf { it.isNotEmpty() }?.let {
                    missingLineIndex = lines.size
                    lines += it
                }
            }
            active.take((2 - lines.size).coerceAtLeast(0)).forEach {
                lines += context.getString(IssueText.kindRes(it.kind), IssueText.subject(it))
            }
            if (summary.readFailed != null && lines.isEmpty()) lines += summary.readFailed
            if (total > lines.size) {
                lines += context.getString(R.string.main_issues_card_more)
            }
            identityLine?.let { lines += it }
            if (automaticEnabled) identity?.switchNotice?.takeIf { it.isNotEmpty() }?.let { lines += it }
            val subtext = SpannableStringBuilder()
            lines.forEachIndexed { index, line ->
                if (index > 0) subtext.append('\n')
                val lineStart = subtext.length
                subtext.append(line)
                if (index == missingLineIndex) {
                    val colonIndex = line.indexOfAny(charArrayOf('：', ':'))
                    val spanEnd = lineStart + if (colonIndex >= 0) colonIndex + 1 else line.length
                    if (spanEnd > lineStart) {
                        subtext.setSpan(
                            ForegroundColorSpan(ContextCompat.getColor(context, R.color.custom_notice_red)),
                            lineStart,
                            spanEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                }
            }
            card.subtext = subtext
        }
        card.visibility = View.VISIBLE
        setProxyIp(summary.proxyIp)
    }

    // CUSTOM #180: the country-IP card of its own: tap = write history, long press = the rule page.
    private fun setProxyIp(state: ProxyIpHomeState?) {
        proxyIpShown = state
        writtenIps = state?.writtenIps.orEmpty()
        val card = proxyIpCard ?: return
        card.text = context.getString(R.string.proxy_ip_source_home_title)
        if (state == null) {
            card.setClearAction(null)
            // nothing to show yet (no rule has run): the card stays, a tap opens the rule page
            card.subtext = context.getString(R.string.proxy_ip_source_home_empty)
            card.setOnClickListener { openProxyIpRules() }
            card.setOnLongClickListener {
                openProxyIpRules()
                true
            }
        } else {
            // CUSTOM #180: "clear" hides the result and change lines until a new result or write
            val prefs = context.getSharedPreferences(CLEAR_PREFS, Context.MODE_PRIVATE)
            val shown = state.cleared(prefs.getString(CLEAR_KEY, null))
            card.setClearAction(
                if (!shown.clearable) null else {
                    {
                        prefs.edit().putString(CLEAR_KEY, state.clearKey).apply()
                        setProxyIp(state)
                    }
                },
            )
            val lines = ProxyIpHistoryStyle.homeLines(context, shown)
            // a failed rule may belong to another profile than the one in use: say which one
            val name = proxyIpTarget?.takeIf { shown.failed && it.first == shown.targetUuid }?.second
            card.subtext = if (name == null) lines else
                SpannableStringBuilder(context.getString(R.string.proxy_ip_source_home_target, name)).append('\n').append(lines)
            card.setOnClickListener { ProxyIpHistoryDialog.show(context, state.targetUuid, null) } // clearing is on the rule page
            card.setOnLongClickListener {
                openProxyIpRules()
                true
            }
        }
        card.visibility = View.VISIBLE
        card.setEndSwitch(true, proxyIpEnabled, onProxyIpEnabledChanged)
    }

    /** CUSTOM #180: redraws the country-IP card only, and only when the name changed. */
    fun setProxyIpTarget(target: Pair<String, String>?) {
        if (target == proxyIpTarget) return
        proxyIpTarget = target
        if (proxyIpShown != null) setProxyIp(proxyIpShown)
    }

    private fun openProxyIpRules() {
        context.startActivity(Intent().setClassName(context, "com.github.kr328.clash.custom.ProxyIpSourceActivity"))
    }

    // The IPs the last country-IP write put into the config; update() marks the ones the proxy card shows.
    private var writtenIps: Set<String> = emptySet()

    private fun markWritten(text: String): String =
        if (writtenIps.isEmpty() || text.isEmpty()) text
        else text.split(' ').joinToString(" ") { if (it in writtenIps) it + WRITTEN_MARK else it }

    fun update(running: Boolean, state: TunnelState): String? {
        geoSiteNotice?.visibility = if (GeoSiteResetNotice.isPending(context)) View.VISIBLE else View.GONE

        if (!running) return null

        // every address the requests went through most recently (CUSTOM.md #7)
        val text = markWritten(state.ipsText { context.getString(R.string.custom_ips_more, it) })

        // does the node in use work (CUSTOM.md #37); nothing is written while that is not known yet
        val age = if (state.reachAt > 0) context.getString(R.string.custom_reach_age, AgeText.reachAgo(context, state.reachAt)) else ""
        val reach = when {
            state.reach > 0 -> context.getString(R.string.custom_reach_ok, state.reach) + age
            state.reach < 0 -> {
                val failure = when {
                    state.reachReason == "timeout" -> context.getString(R.string.custom_reach_fail_timeout)
                    state.reachReason.startsWith("http:") -> context.getString(R.string.custom_reach_fail_http, state.reachReason.substringAfter(':').toIntOrNull() ?: 0)
                    else -> context.getString(R.string.custom_reach_fail_connect)
                }
                failure + age
            }
            else -> ""
        }

        val parts = listOf(text, reach).filter { it.isNotEmpty() }

        return if (parts.isEmpty()) null else " · " + parts.joinToString(" · ")
    }

    private companion object {
        const val WRITTEN_MARK = "※" // after an IP that came from the country-IP auto apply
        const val CLEAR_PREFS = "ui" // the app's UI settings, already part of backups (prefs:ui)
        const val CLEAR_KEY = "custom_proxy_ip_card_cleared"
    }

    private fun openGeoSiteSettings() {
        // the settings activity lives in the app module, so address it by name
        val intent = Intent().setClassName(context, "com.github.kr328.clash.MetaFeatureSettingsActivity")

        context.startActivity(intent)
    }
}
