package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpSelectionTickets
import com.github.kr328.clash.service.custom.ProxyIpSelectionGate
import com.github.kr328.clash.service.custom.ProxyIpSelectionGate.Action
import com.github.kr328.clash.service.custom.ProxyIpSelectionGate.FollowEntry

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

        val plain = listOf(FollowEntry("A", "", ""))
        check(!ProxyIpSelectionGate.anyMayAct(emptyList(), "G", "B"), "no automatic rule: nothing may act")
        check(!ProxyIpSelectionGate.anyMayAct(plain, "G", "  "), "blank name: nothing may act")
        check(!ProxyIpSelectionGate.anyMayAct(plain, "G", "A"), "the stored node again with nothing pending: nothing may act")
        check(ProxyIpSelectionGate.anyMayAct(plain, "G", "B"), "another node may act")
        check(ProxyIpSelectionGate.anyMayAct(listOf(FollowEntry("A", "", "core")), "G", "A"), "the stored node with a pending marker may act")
        check(!ProxyIpSelectionGate.anyMayAct(listOf(FollowEntry("A", "G1", "")), "G2", "B"), "another group than the followed one: nothing may act")
        check(ProxyIpSelectionGate.anyMayAct(listOf(FollowEntry("A", "G1", ""), FollowEntry("C", "", "")), "G2", "B"), "one matching rule is enough")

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
