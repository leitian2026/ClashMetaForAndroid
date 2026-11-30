package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSelection

object ProxyIpSelectionTests {
    fun run() {
        val stable = ProxyIpSelection.selectCountry(
            previous = listOf("2.2.2.2", "1.1.1.1"),
            candidates = listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"),
            count = 2,
        )
        check(stable.selected == listOf("2.2.2.2", "1.1.1.1"), "previous IPs remain stable without rotation")
        check(stable.shortage == 0 && stable.hasCandidates, "enough candidates have no shortage")

        val manualRotate = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3)
        check(manualRotate.selected == listOf("D", "A", "B"), "six candidates continuously rotate")
        val singleRotate = ProxyIpSelection.selectCountry(listOf("A"), listOf("A", "B", "C"), 1)
        check(singleRotate.selected == listOf("B"), "selection advances to next pool item")
        val automaticStable = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3)
        check(automaticStable.selected == listOf("A", "B", "C"), "automatic run does not rotate")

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


        val roundOne = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D", "E", "F"), 3, keepPrevious = true)
        val roundTwo = ProxyIpSelection.selectCountry(roundOne.selected, listOf("A", "B", "C", "D", "E", "F"), 3, keepPrevious = true)
        val roundThree = ProxyIpSelection.selectCountry(roundTwo.selected, listOf("A", "B", "C", "D", "E", "F"), 3, keepPrevious = true)
        check(roundOne.selected == listOf("A", "B", "C") && roundTwo.selected == listOf("A", "B", "C") && roundThree.selected == listOf("A", "B", "C"), "unchanged candidate pool does not rotate")
        val four = ProxyIpSelection.selectCountry(listOf("A", "B", "C"), listOf("A", "B", "C", "D"), 3, keepPrevious = true)
        val fourNext = ProxyIpSelection.selectCountry(four.selected, listOf("A", "B", "C", "D"), 3, keepPrevious = true)
        check(four.selected == listOf("A", "B", "C") && fourNext.selected == listOf("A", "B", "C"), "unchanged candidate pool remains stable")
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

        val keep = ProxyIpSelection.selectCountry(listOf("B", "A"), listOf("A", "B", "C", "D"), 2, keepPrevious = true)
        check(keep.selected == listOf("B", "A"), "keepPrevious retains valid prior selection")
    }
}
