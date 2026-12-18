package com.github.kr328.clash.design.custom

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.R

/**
 * CUSTOM #180: the node rows of the country-IP page in hosts mode that follows a node: one row per node ("node · countries →
 * hosts key"; a tap chooses the countries). The IPs written are shown once, in the "当前写入" block at the bottom of the page.
 */
internal class ProxyIpHostsNodeRows(
    private val context: Context,
    private val container: LinearLayout,
    private val askCounts: ((Map<String, ProxyIpBackup.IpCount>) -> Unit) -> Unit, // CUSTOM #180: IP counts for the picker, asked when it is opened
    private val resolveCounts: (() -> Unit) -> Unit, // CUSTOM #180: the picker's 解析域名 button; the lambda reopens the picker
    private val onChanged: () -> Unit,
) {
    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun render(
        scan: ProxyServerScanner.Result,
        sourceNodes: List<ProxyServerScanner.Node>,
        selections: MutableMap<String, Set<String>>,
        rule: ProxyIpSourceRule?,
    ) {
        val countries = sourceNodes.mapNotNull { ProxyCountryMatcher.match(it.name).countryCode }.distinct().sorted()
        val picks = rule?.nodeCountries.orEmpty() + selections
        scan.nodes.forEach { node ->
            // a node with no entry of its own uses the countries of the node it shares a server with (shown, not saved)
            val donor = ProxyIpNodeCountries.inheritedFrom(picks, node.name, scan.nodes)
            val chosen = picks[node.name] ?: donor?.let { picks[it] } ?: emptySet()
            val inherited = donor?.let { context.getString(R.string.proxy_ip_source_node_inherited, it) }.orEmpty()
            container.addView(TextView(context).apply {
                text = keyLine(node, ProxyIpNodeCountries.summary(chosen, ProxyIpCountryText::label) + inherited)
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { openPicker(node.name, countries, chosen, selections) }
            })
        }
    }

    /** The country picker of a node row; its 解析域名 button resolves the domains, then reopens it with the countries ticked so far. */
    private fun openPicker(name: String, countries: List<String>, chosen: Set<String>, selections: MutableMap<String, Set<String>>) {
        askCounts { counts ->
            ProxyIpSourcePickers.chooseCountries(
                context, countries, chosen, counts,
                onResolve = { now -> resolveCounts { openPicker(name, countries, now, selections) } },
            ) { selections[name] = it; onChanged() }
        }
    }

    /** "node · countries → hosts key"; an IP server is marked as not applicable (its run is skipped). */
    private fun keyLine(node: ProxyServerScanner.Node, countries: String): String {
        val summary = context.getString(R.string.proxy_ip_source_node_country_summary, node.name, countries)
        val key = node.server.trim()
        return when {
            key.isEmpty() -> context.getString(R.string.proxy_ip_source_node_key_none, summary)
            ProxyIpSourceAutoTarget.isIpLiteral(key) -> context.getString(R.string.proxy_ip_source_node_key_ip, summary, key)
            else -> context.getString(R.string.proxy_ip_source_node_key, summary, key)
        }
    }
}
