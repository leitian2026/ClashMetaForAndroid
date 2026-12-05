package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpHealPath

object ProxyIpSelectionHealTests { // #180
    fun run() {
        val nodes = setOf("N1", "N2")
        val isNode: (String) -> Boolean = { it in nodes }

        // direct: the group uses a node of the target config
        check(ProxyIpHealPath.leaf("G", { if (it == "G") "N1" else null }, isNode) == "N1", "a group using a target node gives that node")

        // nested: group -> group -> node
        val chain = mapOf("G" to "G2", "G2" to "N2")
        check(ProxyIpHealPath.leaf("G", { chain[it] }, isNode) == "N2", "nested groups are followed down to a node")

        // not a target node at the end (DIRECT) or unknown group
        check(ProxyIpHealPath.leaf("G", { if (it == "G") "DIRECT" else null }, isNode) == null, "a chain ending outside the target gives nothing")
        check(ProxyIpHealPath.leaf("G", { null }, isNode) == null, "an unknown group or an empty answer gives nothing")
        check(ProxyIpHealPath.leaf(" ", { "N1" }, isNode) == null, "a blank group is not asked")

        // loops and long chains end, and no name is asked twice
        val asked = ArrayList<String>()
        val loop = mapOf("A" to "B", "B" to "A")
        check(ProxyIpHealPath.leaf("A", { asked += it; loop[it] }, isNode) == null, "a loop gives nothing")
        check(asked == listOf("A", "B"), "a loop asks each name once")
        var depth = 0
        check(ProxyIpHealPath.leaf("X0", { depth++; "X" + depth }, isNode) == null && depth == ProxyIpHealPath.MAX_HOPS, "a long chain stops at MAX_HOPS")

        // blanks and spaces in answers
        check(ProxyIpHealPath.leaf("G", { if (it == "G") " N1 " else null }, isNode) == "N1", "an answer is trimmed")

        // healed: only a different name is worth storing
        check(ProxyIpHealPath.healed("N1", "N1") == null, "the same name stores nothing")
        check(ProxyIpHealPath.healed("OLD", "N2") == "N2", "a different name is stored")
        check(ProxyIpHealPath.healed("OLD", null) == null, "nothing found stores nothing")
    }
}
