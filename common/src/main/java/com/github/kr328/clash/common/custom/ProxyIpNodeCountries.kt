package com.github.kr328.clash.common.custom

/** CUSTOM #180: resolves automatic-mode countries per selected target node. */
object ProxyIpNodeCountries {
    /** The node's own hand-picked entry only. */
    fun countriesFor(rule: ProxyIpSourceRule, nodeName: String): Set<String> =
        rule.nodeCountries[nodeName] ?: emptySet()

    /**
     * What the node uses: its own entry when it has one (an empty one means the user chose none), otherwise the
     * entry of the donor node, see [inheritedFrom]. Nothing else is guessed.
     */
    fun effective(rule: ProxyIpSourceRule, nodeName: String, scan: ProxyServerScanner.Result): Set<String> =
        rule.nodeCountries[nodeName]
            ?: inheritedFrom(rule, nodeName, scan.nodes)?.let { rule.nodeCountries[it] }
            ?: emptySet()

    /**
     * The first other node (config order) with the same server that has countries picked, for a node with no entry of
     * its own: nodes that share one hosts key (a second worker on the same IPs) need no second selection. Null when the
     * node has an entry of its own, has no server, or no such node exists.
     */
    fun inheritedFrom(rule: ProxyIpSourceRule, nodeName: String, nodes: List<ProxyServerScanner.Node>): String? =
        inheritedFrom(rule.nodeCountries, nodeName, nodes)

    /** Same as above for a picks map that is not saved yet (the page's draft). */
    fun inheritedFrom(picks: Map<String, Set<String>>, nodeName: String, nodes: List<ProxyServerScanner.Node>): String? {
        if (picks.containsKey(nodeName)) return null
        val server = serverKey(nodes.firstOrNull { it.name == nodeName }?.server) ?: return null
        return nodes.firstOrNull { other ->
            other.name != nodeName && serverKey(other.server) == server && picks[other.name].orEmpty().isNotEmpty()
        }?.name
    }

    private fun serverKey(server: String?): String? =
        server?.trim()?.trimEnd('.')?.lowercase()?.takeIf { it.isNotEmpty() }

    fun summary(countries: Set<String>, label: (String) -> String = { it }): String =
        when {
            countries.isEmpty() -> "不选择国家"
            countries.size == 1 -> label(countries.first())
            else -> countries.sorted().joinToString("、") { label(it) }
        }
}
