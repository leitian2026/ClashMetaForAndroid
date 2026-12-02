package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpLatestTicket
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

        val tickets = ProxyIpLatestTicket()
        val a = tickets.next()
        check(tickets.isLatest(a), "a lone event is the latest")
        val b = tickets.next()
        check(!tickets.isLatest(a) && tickets.isLatest(b), "a newer event supersedes the older one")
    }
}
