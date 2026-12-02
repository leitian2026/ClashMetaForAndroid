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

        val set = setOf("JP")
        val ok = "应用完成，IP 无变化"
        check(ProxyIpSelectionGate.sameKey("a.example", "A.example.", set, set, "", true, ok), "same server and countries only store the node name")
        check(!ProxyIpSelectionGate.sameKey("a.example", "b.example", set, set, "", true, ok), "another server is applied")
        check(!ProxyIpSelectionGate.sameKey("a.example", "a.example", set, setOf("US"), "", true, ok), "other countries are applied")
        check(!ProxyIpSelectionGate.sameKey("a.example", "a.example", set, set, "core", true, ok), "a pending marker is applied")
        check(!ProxyIpSelectionGate.sameKey("a.example", "a.example", set, set, "", false, ok), "nothing written yet is applied")
        check(!ProxyIpSelectionGate.sameKey("a.example", "a.example", set, set, "", true, "核心校验失败，保留原配置"), "a failed last run is retried")
        check(!ProxyIpSelectionGate.sameKey(null, "a.example", set, set, "", true, ok) && !ProxyIpSelectionGate.sameKey("a.example", " ", set, set, "", true, ok), "unknown or blank server is applied")
        check(ProxyIpSelectionGate.APPLIED_PREFIX == "应用完成", "prefix matches ProxyIpResultText.head")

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

        val one = FollowEntry("A", "G1", "", "t1")
        check(FollowEntry("A", "", "").targetUuid == "", "the target id of an entry is optional")
        check(ProxyIpSelectionGate.entryMayAct(one, "G1", "B"), "entry: another node of the followed group may act")
        check(!ProxyIpSelectionGate.entryMayAct(one, "G2", "B"), "entry: another group does not act")
        check(!ProxyIpSelectionGate.entryMayAct(one, "G1", "A"), "entry: the stored node with nothing pending does not act")
        check(ProxyIpSelectionGate.entryMayAct(one.copy(pendingRerun = "core"), "G1", "A"), "entry: the stored node with a marker acts")
        check(!ProxyIpSelectionGate.entryMayAct(one, "G1", "  "), "entry: blank name does not act")

        val mixed = listOf(one, FollowEntry("A", "", "", "t2"), FollowEntry("A", "G3", "", "t3"), FollowEntry("B", "G1", "", "t4"))
        check(ProxyIpSelectionGate.groupsToQuery(mixed, setOf("G3")) == setOf("G1"), "only followed groups without a stored selection are asked, once each")
        check(ProxyIpSelectionGate.groupsToQuery(mixed, emptySet()) == setOf("G1", "G3"), "a rule without followGroup has no group to ask about")
        check(ProxyIpSelectionGate.groupsToQuery(emptyList(), emptySet()).isEmpty(), "no automatic rule: no group is asked")

        val tickets = ProxyIpSelectionTickets()
        val a = tickets.next("G1")
        check(tickets.isLatest(a, "G1", "") && tickets.isLatest(a, "G1", "G1"), "a lone event is the latest")
        val b = tickets.next("G1")
        check(!tickets.isLatest(a, "G1", "") && tickets.isLatest(b, "G1", ""), "a newer event supersedes the older one")
        check(!tickets.isLatest(a, "G1", "G1") && tickets.isLatest(b, "G1", "G1"), "a newer event of the same group supersedes for a followed group")
        val c = tickets.next("G2")
        check(tickets.isLatest(b, "G1", "G1"), "an event of another group does not cancel a followed group")
        check(!tickets.isLatest(b, "G1", "") && tickets.isLatest(c, "G2", ""), "an every-group rule is superseded by any newer event")
        check(ProxyIpSelectionGate.DEBOUNCE_MS in 1_000L..5_000L, "selection events wait a short while so quick switches act only once")
        val quick = ProxyIpSelectionTickets()
        val first = quick.next("G1")
        val second = quick.next("G1")
        check(!quick.isLatest(first, "G1", "G1") && quick.isLatest(second, "G1", "G1"), "after the wait only the last of two quick switches is still the latest")
    }
}
