package com.github.kr328.clash.service.custom

/** CUSTOM #180: pure walk from a followed proxy group down to the target-config node the core really uses. No Android dependency. */
object ProxyIpHealPath {
    const val MAX_HOPS = 6

    /**
     * Follows [group] through nested groups: [queryNow] gives what a group currently uses (null for a non-group or an empty
     * answer), [isTargetNode] says whether a name is a usable node of the target config. Returns the first name that is
     * a target node, or null when the chain ends, loops or is longer than [MAX_HOPS]. Never asks about a name twice.
     */
    fun leaf(group: String, queryNow: (String) -> String?, isTargetNode: (String) -> Boolean): String? {
        if (group.isBlank()) return null
        val seen = HashSet<String>()
        var current = group
        repeat(MAX_HOPS) {
            if (!seen.add(current)) return null
            val next = queryNow(current)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (isTargetNode(next)) return next
            current = next
        }
        return null
    }

    /** The node name to store: null when nothing better than [stored] was found. */
    fun healed(stored: String, found: String?): String? = found?.takeIf { it != stored }
}
