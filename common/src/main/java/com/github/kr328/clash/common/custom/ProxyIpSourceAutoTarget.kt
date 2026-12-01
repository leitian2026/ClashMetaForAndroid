package com.github.kr328.clash.common.custom

/** #180: resolve the currently selected proxy node name to its server value in the target YAML. */
object ProxyIpSourceAutoTarget {
    fun resolve(selectedName: String?, scan: ProxyServerScanner.Result): String? {
        val name = selectedName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return scan.nodes.firstOrNull { it.name == name }?.server?.trim()
            ?.takeIf { it.isNotEmpty() }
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
