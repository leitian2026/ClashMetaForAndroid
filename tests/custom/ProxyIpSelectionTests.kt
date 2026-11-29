package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSelection

object ProxyIpSelectionTests {
    fun run() {
        val stable = ProxyIpSelection.selectCountry(
            previous = listOf("2.2.2.2", "1.1.1.1"),
            candidates = listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"),
            count = 2,
        )
        check(stable.selected == listOf("2.2.2.2", "1.1.1.1"), "existing country IPs keep their previous order")
        check(stable.shortage == 0 && stable.hasCandidates, "enough candidates have no shortage")

        val filled = ProxyIpSelection.selectCountry(
            previous = listOf("9.9.9.9"),
            candidates = listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"),
            count = 2,
        )
        check(filled.selected == listOf("1.1.1.1", "2.2.2.2"), "missing previous IPs are filled in subscription order")

        val short = ProxyIpSelection.selectCountry(
            previous = emptyList(),
            candidates = listOf("1.1.1.1"),
            count = 3,
        )
        check(short.selected == listOf("1.1.1.1") && short.shortage == 2, "short candidate list reports the shortage")

        val absent = ProxyIpSelection.selectCountry(
            previous = listOf("9.9.9.9"),
            candidates = emptyList(),
            count = 1,
        )
        check(!absent.hasCandidates && absent.selected.isEmpty(), "no candidates tells caller to retain original target value")

        val assignments = ProxyIpSelection.selectServerAssignments(
            previous = listOf("2.2.2.2", "9.9.9.9", null),
            candidates = listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"),
        )
        check(
            assignments == listOf("2.2.2.2", "1.1.1.1", "3.3.3.3"),
            "server assignments preserve valid IPs and fill remaining nodes in subscription order",
        )

        val insufficient = ProxyIpSelection.selectServerAssignments(
            previous = listOf("9.9.9.9", null, null),
            candidates = listOf("1.1.1.1"),
        )
        check(
            insufficient == listOf("1.1.1.1", null, null),
            "server assignment shortage leaves unmatched nodes unchanged",
        )
    }
}
