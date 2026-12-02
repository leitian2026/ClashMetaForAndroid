package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSelection

object ProxyIpSelectionTests {
    fun run() {
        val diverse = ProxyIpSelection.selectCountry(emptyList(), listOf("1.1.1.1", "1.1.1.2", "2.2.2.2"), 2, keepPrevious = true)
        check(diverse.selected == listOf("1.1.1.1", "2.2.2.2"), "free slots prefer another /24")
        val sameGroup = ProxyIpSelection.selectCountry(emptyList(), listOf("1.1.1.1", "1.1.1.2", "1.1.1.3"), 2, keepPrevious = true)
        check(sameGroup.selected == listOf("1.1.1.1", "1.1.1.2") && sameGroup.shortage == 0, "one /24 only falls back to subscription order")
        val keepGroup = ProxyIpSelection.selectCountry(listOf("1.1.1.1"), listOf("1.1.1.2", "1.1.1.1", "3.3.3.3"), 2, keepPrevious = true)
        check(keepGroup.selected == listOf("1.1.1.1", "3.3.3.3"), "a kept IP counts for its /24 and is never swapped")
        check(
            ProxyIpSelection.sortedIpv4(listOf("10.0.0.10", "x", "10.0.0.9", "9.9.9.9")) == listOf("9.9.9.9", "10.0.0.9", "10.0.0.10", "x"),
            "IPv4 sorts numerically, other values last",
        )

        val stable = ProxyIpSelection.selectCountry(
            previous = listOf("2.2.2.2", "1.1.1.1"),
            candidates = listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"),
            count = 2,
        )
        check(stable.selected == listOf("2.2.2.2", "3.3.3.3"), "selection advances past the last previous IP")
        check(stable.shortage == 0 && stable.hasCandidates, "enough candidates have no shortage")

        val manualRotate = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3)
        check(manualRotate.selected == listOf("D", "A", "B"), "four candidates rotate from the last previous IP")
        val singleRotate = ProxyIpSelection.selectCountry(listOf("A"), listOf("A", "B", "C"), 1)
        check(singleRotate.selected == listOf("B"), "selection advances to next pool item")
        val automaticStable = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3)
        check(automaticStable.selected == listOf("D", "A", "B"), "default parameters rotate past the last previous IP")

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


        val six = listOf("A", "B", "C", "D", "E", "F")
        val roundOne = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), six, 3)
        val roundTwo = ProxyIpSelection.selectCountry(roundOne.selected, six, 3)
        val roundThree = ProxyIpSelection.selectCountry(roundTwo.selected, six, 3)
        check(
            roundOne.selected == listOf("D", "E", "F") && roundTwo.selected == listOf("A", "B", "C") &&
                roundThree.selected == listOf("D", "E", "F"),
            "six candidates rotate in consecutive batches",
        )
        val four = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3)
        val fourNext = ProxyIpSelection.selectCountry(four.selected, listOf("A", "B", "C", "D"), 3)
        check(
            four.selected == listOf("D", "A", "B") && fourNext.selected == listOf("C", "D", "A"),
            "four candidates wrap around the pool",
        )
        val keepSix = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), six, 3, keepPrevious = true)
        val keepSixNext = ProxyIpSelection.selectCountry(keepSix.selected, six, 3, keepPrevious = true)
        check(keepSix.selected == listOf("A", "B", "C") && keepSixNext.selected == listOf("A", "B", "C"), "keepPrevious keeps an unchanged pool stable")
        val changed = ProxyIpSelection.selectCountry(listOf("old", "A", "B"), listOf("A", "B", "C", "D"), 3)
        check(changed.selected == listOf("C", "D", "A"), "old IP is outside pool and selection wraps")
        val allAvailable = ProxyIpSelection.selectCountry(listOf("C"), listOf("A", "B"), 4)
        check(allAvailable.selected == listOf("A", "B") && allAvailable.shortage == 2, "small candidate set preserves subscription order and shortage")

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

        val grown = ProxyIpSelection.selectCountry(listOf("A", "B"), listOf("A", "B", "C", "D", "E"), 2, keepPrevious = true)
        check(grown.selected == listOf("A", "B"), "keepPrevious keeps IPs still in a grown pool")
        val vanished = ProxyIpSelection.selectCountry(listOf("A", "B"), listOf("B", "C", "D"), 2, keepPrevious = true)
        check(vanished.selected == listOf("B", "C"), "keepPrevious replaces only the vanished IP")
        val keep = ProxyIpSelection.selectCountry(listOf("B", "A"), listOf("A", "B", "C", "D"), 2, keepPrevious = true)
        check(keep.selected == listOf("B", "A"), "keepPrevious retains valid prior selection")

        val serverPool = listOf("A", "B", "C", "D")
        check(
            ProxyIpSelection.selectServerAssignments(listOf("A", "B"), serverPool) == listOf("A", "B"),
            "automatic server assignment keeps the IPs still in the pool",
        )
        check(
            ProxyIpSelection.selectServerAssignments(listOf("A", "B"), serverPool, rotate = true) == listOf("C", "D"),
            "manual server rotation moves every node to the next batch",
        )
        check(
            ProxyIpSelection.selectServerAssignments(listOf("C", "D"), serverPool, rotate = true) == listOf("A", "B"),
            "manual server rotation wraps around the pool",
        )
        check(
            ProxyIpSelection.selectServerAssignments(listOf("A", "B"), listOf("A", "B"), rotate = true) == listOf("A", "B"),
            "manual server rotation without a spare candidate keeps the stable assignment",
        )
        check(
            ProxyIpSelection.selectServerAssignments(listOf("9.9.9.9", null), listOf("A", "B", "C"), rotate = true) == listOf("A", "B"),
            "manual server rotation starts at the pool head when no IP in use is in the pool",
        )
    }
}
