package com.github.kr328.clash.design.custom

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import android.widget.TextView
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.R
import com.google.android.material.color.MaterialColors

/**
 * CUSTOM #180: the node rows of the country-IP page in hosts mode that follows a node. A node with countries gets a row (its
 * line, then the IPs written for its countries, one per line); the nodes without countries (and IP-server nodes, which are
 * skipped) sit behind one "N more" row that expands them.
 */
internal class ProxyIpHostsNodeRows(
    private val context: Context,
    private val container: LinearLayout,
    private val onChanged: () -> Unit,
) {
    private var showInactive = false

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun render(
        scan: ProxyServerScanner.Result,
        sourceNodes: List<ProxyServerScanner.Node>,
        selections: MutableMap<String, Set<String>>,
        rule: ProxyIpSourceRule?,
    ) {
        val countries = sourceNodes.mapNotNull { ProxyCountryMatcher.match(it.name).countryCode }.distinct().sorted()
        val rows = scan.nodes.map { node ->
            val chosen = selections[node.name] ?: rule?.nodeCountries?.get(node.name) ?: emptySet()
            Triple(node, chosen, chosen.isEmpty() || ProxyIpSourceAutoTarget.isIpLiteral(node.server))
        }
        val hidden = rows.count { it.third }
        val canCollapse = hidden > 0 && hidden < rows.size // all of them without countries (a new rule): show them all
        val collapsed = canCollapse && !showInactive
        val last = rule?.history?.firstOrNull()
        rows.forEach { (node, chosen, inactive) ->
            if (collapsed && inactive) return@forEach
            container.addView(TextView(context).apply {
                text = ProxyIpHistoryStyle.nodeRow(context, keyLine(node, ProxyIpNodeCountries.summary(chosen)), writtenIps(rule, node, chosen), last)
                setPadding(0, dp(6), 0, dp(6))
                setLineSpacing(dp(3).toFloat(), 1f)
                if (inactive && canCollapse) alpha = 0.6f
                setOnClickListener { ProxyIpSourcePickers.chooseCountries(context, countries, chosen) { selections[node.name] = it; onChanged() } }
            })
        }
        if (canCollapse) {
            container.addView(TextView(context).apply {
                text = context.getString(if (collapsed) R.string.proxy_ip_source_nodes_collapsed else R.string.proxy_ip_source_nodes_expanded, hidden)
                textSize = 14f
                setTextColor(MaterialColors.getColor(context, com.google.android.material.R.attr.colorPrimary, Color.GRAY))
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener {
                    showInactive = !showInactive
                    onChanged()
                }
            })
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

    /** Only the node the rule currently follows has its countries' IPs in hosts, so only its row shows them. */
    private fun writtenIps(rule: ProxyIpSourceRule?, node: ProxyServerScanner.Node, chosen: Set<String>): Map<String, List<String>> {
        if (rule == null || node.name != rule.hostsDomain || ProxyIpSourceAutoTarget.isIpLiteral(node.server)) return emptyMap()
        return chosen.sorted().mapNotNull { code -> rule.lastWrittenIps[code]?.takeIf { it.isNotEmpty() }?.let { code to it } }.toMap()
    }
}
