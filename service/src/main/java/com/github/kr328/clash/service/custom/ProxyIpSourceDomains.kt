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
