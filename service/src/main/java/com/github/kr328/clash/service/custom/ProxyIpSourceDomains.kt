package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyServerScanner

/**
 * #180: which source domains a run asks the core to resolve. The planner and the pre-resolve step (before the apply
 * lock is taken) both use this, so the domains they ask for cannot drift apart. No Android dependency.
 */
object ProxyIpSourceDomains {
    /** Domain servers (lower case, no trailing dot, node order) of the source nodes whose country is in [countries]. */
    fun of(
        scan: ProxyServerScanner.Result,
        countries: Set<String>,
        matches: List<ProxyCountryMatcher.Match>?,
    ): Set<String> {
        val domains = LinkedHashSet<String>()
        scan.nodes.forEachIndexed { index, node ->
            val match = matches?.getOrNull(index) ?: ProxyCountryMatcher.match(node.name)
            val code = match.countryCode ?: return@forEachIndexed
            if (code !in countries) return@forEachIndexed
            val server = node.server.trim()
            if (isDomain(server)) domains += server.lowercase().trimEnd('.')
        }
        return domains
    }

    /**
     * #180: per selected country, the pool entries in node order (a domain to resolve or a literal public IPv4, exactly
     * what the candidate pool is built from) with the IPs written last time, for the staged resolve of automatic runs.
     */
    internal fun needs(
        scan: ProxyServerScanner.Result,
        countries: Set<String>,
        matches: List<ProxyCountryMatcher.Match>?,
        previous: Map<String, List<String>>,
        count: Int,
        isLiteral: (String) -> Boolean,
    ): List<ProxyIpStagedResolve.Need> {
        val orders = LinkedHashMap<String, ArrayList<ProxyIpStagedResolve.Item>>()
        countries.forEach { orders[it] = ArrayList() }
        scan.nodes.forEachIndexed { index, node ->
            val match = matches?.getOrNull(index) ?: ProxyCountryMatcher.match(node.name)
            val order = orders[match.countryCode ?: return@forEachIndexed] ?: return@forEachIndexed
            val server = node.server.trim()
            if (isLiteral(node.server)) order.add(ProxyIpStagedResolve.Item(null, node.server))
            else if (isDomain(server)) order.add(ProxyIpStagedResolve.Item(server.lowercase().trimEnd('.'), null))
        }
        return orders.map { (country, order) -> ProxyIpStagedResolve.Need(order, previous[country].orEmpty(), count) }
    }

    fun isDomain(value: String): Boolean {
        if (value.length !in 3..253 || value.contains(':') || value.contains('/') || value.contains(' ')) return false
        val labels = value.trimEnd('.').split('.')
        if (labels.size < 2 || labels.last().all(Char::isDigit)) return false
        return labels.all { label ->
            label.isNotEmpty() && label.length <= 63 && label.first() != '-' && label.last() != '-' &&
                label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
        }
    }
}
