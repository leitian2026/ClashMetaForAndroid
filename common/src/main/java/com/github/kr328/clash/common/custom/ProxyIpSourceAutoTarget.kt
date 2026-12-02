package com.github.kr328.clash.common.custom

/** #180: resolve the currently selected proxy node name to its server value in the target YAML. */
object ProxyIpSourceAutoTarget {
    fun resolve(selectedName: String?, scan: ProxyServerScanner.Result): String? {
        val name = selectedName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return scan.nodes.firstOrNull { it.name == name }?.server?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    /**
     * CUSTOM #180: true when a node's server is a literal IPv4 / IPv6 address (IPv6 may be bracketed or carry a zone).
     * hosts maps domain -> IP, so such a server is useless as a hosts key. Pure string checks, no resolving.
     */
    fun isIpLiteral(server: String): Boolean {
        var value = server.trim()
        if (value.startsWith('[') && value.endsWith(']')) value = value.substring(1, value.length - 1)
        if (value.isEmpty()) return false
        if (':' in value) {
            val address = value.substringBefore('%')
            return address.count { it == ':' } >= 2 && address.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part -> part.length in 1..3 && part.all(Char::isDigit) && part.toInt() <= 255 }
    }

    /** CUSTOM #180: prepare a temporary rule for planning without losing node-name country overrides. */
    fun planningRule(rule: ProxyIpSourceRule, domain: String): ProxyIpSourceRule {
        val selectedName = rule.hostsDomain
        val countries = ProxyIpNodeCountries.countriesFor(rule, selectedName)
        return rule.copy(
            hostsDomain = domain,
            nodeCountries = rule.nodeCountries + (domain to countries),
        )
    }

    /** CUSTOM #180: retain the selected node name and its persisted overrides after planning. */
    fun keepSelected(
        planned: ProxyIpSourceRule,
        original: ProxyIpSourceRule,
    ): ProxyIpSourceRule {
        if (original.mode != ProxyIpSourceRule.Mode.Hosts || !original.hostsAutoTarget) {
            return planned
        }
        return planned.copy(
            hostsDomain = original.hostsDomain,
            nodeCountries = original.nodeCountries,
        )
    }
}
