package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpSelectionTickets
import com.github.kr328.clash.service.custom.ProxyIpSelectionGate
import com.github.kr328.clash.service.custom.ProxyIpSelectionGate.Action

object ProxyIpSelectionGateTests { // #180
    fun run() {
        var asked = 0
        val node: () -> Boolean = { asked++; true }
        val notNode: () -> Boolean = { asked++; false }

        check(ProxyIpSelectionGate.decide("A", "", "A", node) == Action.KEEP && asked == 0, "same node with nothing pending is kept without reading the target")
        check(ProxyIpSelectionGate.decide("A", "core", "A", node) == Action.FOLLOW, "same node with a pending marker still follows")
        check(ProxyIpSelectionGate.decide("A", "", "B", node) == Action.FOLLOW, "another target node is followed")
        check(ProxyIpSelectionGate.decide("A", "", "B", notNode) == Action.IGNORE, "a name that is not a target node keeps the stored node")
        check(ProxyIpSelectionGate.decide("A", "", "  ", node) == Action.IGNORE, "blank name is ignored")
        check(ProxyIpSelectionGate.decide("", "", "B", node) == Action.FOLLOW, "first selection with no stored node follows")

        check(ProxyIpSelectionGate.groupMatches("", "A"), "empty followGroup follows every group")
        check(ProxyIpSelectionGate.groupMatches("A", "A"), "the followed group matches")
        check(!ProxyIpSelectionGate.groupMatches("A", "B"), "another group does not match a followGroup")

        val tickets = ProxyIpSelectionTickets()
        val a = tickets.next("G1")
        check(tickets.isLatest(a, "G1", "") && tickets.isLatest(a, "G1", "G1"), "a lone event is the latest")
        val b = tickets.next("G1")
        check(!tickets.isLatest(a, "G1", "") && tickets.isLatest(b, "G1", ""), "a newer event supersedes the older one")
        check(!tickets.isLatest(a, "G1", "G1") && tickets.isLatest(b, "G1", "G1"), "a newer event of the same group supersedes for a followed group")
        val c = tickets.next("G2")
        check(tickets.isLatest(b, "G1", "G1"), "an event of another group does not cancel a followed group")
        check(!tickets.isLatest(b, "G1", "") && tickets.isLatest(c, "G2", ""), "an every-group rule is superseded by any newer event")
    }
}
