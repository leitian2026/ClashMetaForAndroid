package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpPortPlan

object ProxyIpPortPlanTests {
    fun run() {
        val allSame = ProxyIpPortPlan.select(
            previous = listOf("A", "B"),
            candidates = listOf("A", "B", "C"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("443")),
            count = 2,
        ).result!!
        check(allSame.selected == listOf("C", "A"), "uniform source ports rotate past the last previous IP")
        check(allSame.shortage == 0, "uniform source ports have no shortage")
        val rotateOne = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C"), mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("443")), 1).result!!
        check(rotateOne.selected == listOf("B"), "manual single IP rotates within selected port group")


        val filtered = ProxyIpPortPlan.select(
            previous = listOf("A", "B", "C"),
            candidates = listOf("A", "B", "C", "D"),
            sourcePorts = mapOf(
                "A" to setOf("443"), "B" to setOf("443"),
                "C" to setOf("2980"), "D" to setOf("443"),
            ),
            count = 2,
        ).result!!
        check(filtered.port == "443" && filtered.selected == listOf("D", "A"), "same-port candidates rotate within the port group")

        val firstChoosesOtherPort = ProxyIpPortPlan.select(
            previous = listOf("A", "B"),
            candidates = listOf("A", "B", "C", "D"),
            sourcePorts = mapOf(
                "A" to setOf("443"), "B" to setOf("2980"),
                "C" to setOf("2980"), "D" to setOf("443"),
            ),
            count = 2,
        ).result!!
        check(firstChoosesOtherPort.port == "443" && firstChoosesOtherPort.selected == listOf("A", "D"), "a manual run stays on the port of the kept IP when no other port has more candidates")

        val shortage = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B", "C"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("2980")),
            count = 3,
        ).result!!
        check(shortage.selected == listOf("A", "B") && shortage.shortage == 1, "same-port shortage writes every matching candidate")
        check(shortage.message == "同端口候选不足，本次写入 2 个（端口 443）；其他端口候选：2980 有 1 个", "same-port shortage names the other ports and their candidates")

        val unknownOther = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B"),
            sourcePorts = mapOf("A" to setOf("443")),
            count = 2,
        ).result!!
        check(unknownOther.selected == listOf("A"), "other candidates with unreadable ports are excluded without rejecting")

        val unknownFirst = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B"),
            sourcePorts = mapOf("B" to setOf("443")),
            count = 1,
        )
        check(unknownFirst.result?.selected == listOf("B") && unknownFirst.result?.port == "443", "IPs with unreadable ports are skipped before choosing the first IP")

        val conflictingFirst = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B"),
            sourcePorts = mapOf("A" to setOf("443", "2980"), "B" to setOf("443")),
            count = 1,
        )
        check(conflictingFirst.result?.selected == listOf("A") && conflictingFirst.result?.port == "443", "an IP listed on several ports counts for each of them, so A is usable on the larger port 443")

        val nothingUsable = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B"),
            sourcePorts = mapOf("A" to emptySet()),
            count = 1,
        )
        check(nothingUsable.result == null && nothingUsable.error != null, "no IP with a known port skips only this country")

        val conflictingOther = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B", "C"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("443", "2980"), "C" to setOf("443")),
            count = 3,
        ).result!!
        check(conflictingOther.selected == listOf("A", "B", "C") && conflictingOther.port == "443", "an IP also listed on another port is a candidate of the chosen port")

        val rotateBack = ProxyIpPortPlan.select(
            previous = listOf("D", "A"),
            candidates = listOf("A", "B", "C", "D"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("2980"), "C" to setOf("443"), "D" to setOf("2980")),
            count = 1,
        ).result!!
        val nextRound = ProxyIpPortPlan.select(
            previous = rotateBack.selected,
            candidates = listOf("A", "B", "C", "D"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("2980"), "C" to setOf("443"), "D" to setOf("2980")),
            count = 1,
        ).result!!
        check(rotateBack.port == "2980" && rotateBack.selected == listOf("B") && nextRound.port == "2980" && nextRound.selected == listOf("D"), "manual rotation stays inside the port: B then D on 2980")

        // The previous port is gone: the port with the most candidates is chosen, not the one listed first.
        val ports = mapOf("A" to setOf("8443"), "B" to setOf("443"), "C" to setOf("443"), "D" to setOf("8443"), "E" to setOf("443"))
        val goneAuto = ProxyIpPortPlan.select(listOf("X"), listOf("A", "B", "C", "D", "E"), ports, 3, keepPrevious = true).result!!
        check(goneAuto.port == "443" && goneAuto.selected == listOf("B", "C", "E") && goneAuto.shortage == 0, "auto run without a previous IP picks the port with most candidates")
        val goneManual = ProxyIpPortPlan.select(emptyList(), listOf("A", "B", "C", "D", "E"), ports, 3).result!!
        check(goneManual.port == "443" && goneManual.selected == listOf("B", "C", "E"), "manual run without a previous IP picks the port with most candidates")
        val tie = ProxyIpPortPlan.select(emptyList(), listOf("A", "B", "C", "D"), mapOf("A" to setOf("8443"), "B" to setOf("443"), "C" to setOf("443"), "D" to setOf("8443")), 2, keepPrevious = true).result!!
        check(tie.port == "8443" && tie.selected == listOf("A", "D"), "equal counts go to the port listed first")
        val staysOnPort = ProxyIpPortPlan.select(listOf("D"), listOf("A", "B", "C", "D", "E"), ports, 2, keepPrevious = true).result!!
        check(staysOnPort.port == "8443" && staysOnPort.selected == listOf("D", "A"), "a previous IP still usable keeps its port even if another port has more candidates")

        newRuleTests()
        manualAndHoldTests()

        val stablePort = ProxyIpPortPlan.select(listOf("B", "A"), listOf("A", "B", "C"), mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("443")), 2, keepPrevious = true).result!!
        check(stablePort.selected == listOf("B", "A"), "keepPrevious retains usable IPs")
        val vanishedPort = ProxyIpPortPlan.select(listOf("A", "B"), listOf("B", "C", "D"), mapOf("B" to setOf("443"), "C" to setOf("443"), "D" to setOf("443")), 2, keepPrevious = true).result!!
        check(vanishedPort.selected == listOf("B", "C") && vanishedPort.port == "443", "keepPrevious replaces only the vanished IP in the port group")
    }

    /** #180: port choice when the previous port is gone, shortage, multi-port IPs, settled and shared ports. */
    private fun newRuleTests() {
        // 3: a port that cannot fill the count is left only when another port can.
        val switchPorts = mapOf("A" to setOf("443"), "B" to setOf("8443"), "C" to setOf("8443"), "D" to setOf("8443"))
        val switched = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D"), switchPorts, 3, keepPrevious = true, previousPort = "443").result!!
        check(switched.port == "8443" && switched.selected == listOf("B", "C", "D") && switched.shortage == 0, "an automatic run moves to a port that can fill the count")
        val noSwitch = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C"), mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("8443")), 3, keepPrevious = true, previousPort = "443").result!!
        check(noSwitch.port == "443" && noSwitch.selected == listOf("A", "B") && noSwitch.shortage == 1, "no other port can fill the count: stay on the previous port")
        check(noSwitch.message == "同端口候选不足，本次写入 2 个（端口 443）；其他端口候选：8443 有 1 个", "staying with a shortage names the other port")
        val manualRotation = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D"), switchPorts, 3).result!!
        check(manualRotation.port == "8443" && manualRotation.selected == listOf("B", "C", "D"), "a manual run keeps the normal rotation: the first IP of the next batch decides the port")
        val others = ProxyIpPortPlan.select(
            emptyList(), listOf("A", "B", "C", "D", "E"),
            mapOf("A" to setOf("1"), "B" to setOf("2"), "C" to setOf("2"), "D" to setOf("3"), "E" to setOf("4")), 3, keepPrevious = true,
        ).result!!
        check(others.message == "同端口候选不足，本次写入 2 个（端口 2）；其他端口候选：1 有 1 个、3 有 1 个、4 有 1 个", "the shortage message names at most three other ports")
        val moreOthers = ProxyIpPortPlan.select(
            emptyList(), listOf("A", "B", "C", "D", "E", "F"),
            mapOf("A" to setOf("1"), "B" to setOf("2"), "C" to setOf("2"), "D" to setOf("3"), "E" to setOf("4"), "F" to setOf("5")), 3, keepPrevious = true,
        ).result!!
        check(moreOthers.message.endsWith("1 有 1 个、3 有 1 个、4 有 1 个 等"), "more than three other ports end with 等")

        // 5: an IP the source lists on several ports is a candidate of each of them.
        val multi = mapOf("X" to setOf("443", "8443"), "Y" to setOf("443"), "Z" to setOf("8443"))
        val multiStay = ProxyIpPortPlan.select(listOf("X"), listOf("X", "Y", "Z"), multi, 2, keepPrevious = true, previousPort = "8443").result!!
        check(multiStay.port == "8443" && multiStay.selected == listOf("X", "Z"), "a multi-port IP stays on the previous port")
        val multiNoPrevious = ProxyIpPortPlan.select(listOf("X"), listOf("X", "Y", "Z"), multi, 2, keepPrevious = true).result!!
        check(multiNoPrevious.port == "443" && multiNoPrevious.selected == listOf("X", "Y"), "without a known previous port a multi-port IP takes its port with most candidates (the first listed on a tie)")

        // 7: a port settled for the other countries is taken when this country has a candidate on it.
        val fixedPorts = mapOf("A" to setOf("8443"), "B" to setOf("8443"), "C" to setOf("443"))
        val fixed = ProxyIpPortPlan.select(emptyList(), listOf("A", "B", "C"), fixedPorts, 1, keepPrevious = true, fixedPort = "443").result!!
        check(fixed.port == "443" && fixed.selected == listOf("C"), "the settled port wins over this country's own largest port")
        val fixedManual = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C"), fixedPorts, 1, fixedPort = "443").result!!
        check(fixedManual.port == "443" && fixedManual.selected == listOf("C"), "a manual run follows the settled port too")
        val fixedMissing = ProxyIpPortPlan.select(emptyList(), listOf("A", "B", "C"), fixedPorts, 1, keepPrevious = true, fixedPort = "9999").result!!
        check(fixedMissing.port == "8443", "a settled port this country has no candidate on is ignored (the caller then skips it as a port conflict)")

        // 8: one port for all countries of an automatic write.
        val sharedPorts = mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("8443"), "D" to setOf("8443"), "E" to setOf("443"))
        check(ProxyIpPortPlan.sharedPort(listOf(listOf("A", "B", "C"), listOf("D", "E")), sharedPorts, 2) == "443", "the port that fills the most countries wins")
        val sharedTie = mapOf("A" to setOf("443"), "B" to setOf("8443"), "C" to setOf("443"), "D" to setOf("8443"))
        check(ProxyIpPortPlan.sharedPort(listOf(listOf("A", "B"), listOf("C", "D")), sharedTie, 1) == "443", "equal ports go to the one listed first")
        check(ProxyIpPortPlan.sharedPort(listOf(listOf("A", "B"), listOf("C", "D")), sharedTie, 1, previousPort = "8443") == "8443", "equal ports go to the previous port")
        val coverBeatsStay = mapOf("A" to setOf("443"), "B" to setOf("8443"), "C" to setOf("8443"))
        check(ProxyIpPortPlan.sharedPort(listOf(listOf("A"), listOf("B"), listOf("C")), coverBeatsStay, 1, previousPort = "443") == "8443", "filling more countries beats staying on the previous port")
        check(ProxyIpPortPlan.sharedPort(emptyList(), sharedPorts, 1) == null, "no country: no shared port")
        check(ProxyIpPortPlan.sharedPort(listOf(listOf("Q")), sharedPorts, 1) == null, "no IP with a known port: no shared port")
    }

    /** #180: manual rotation inside the port, skipped countries' old IPs, and holding a port change for one run. */
    private fun manualAndHoldTests() {
        val rotate = mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("443"), "D" to setOf("8443"))
        val inside = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D"), rotate, 1).result!!
        check(inside.port == "443" && inside.selected == listOf("B"), "manual: rotates inside the current port while it has more candidates than the count")
        val noMore = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C"), mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("8443")), 2).result!!
        check(noMore.port == "443" && noMore.selected == listOf("A", "B"), "manual: nothing to rotate to and no bigger port: stay")
        val bigger = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D"), mapOf("A" to setOf("443"), "B" to setOf("8443"), "C" to setOf("8443"), "D" to setOf("8443")), 1).result!!
        check(bigger.port == "8443" && bigger.selected == listOf("B"), "manual: nothing to rotate to: move to a port with more candidates")
        val cycle = mapOf("A" to setOf("443"), "B" to setOf("2000"), "C" to setOf("2000"), "D" to setOf("3000"), "E" to setOf("3000"), "F" to setOf("3000"))
        val fill = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D", "E", "F"), cycle, 3, previousPort = "443").result!!
        check(fill.port == "3000" && fill.selected == listOf("D", "E", "F"), "manual: the next port that can fill the count is preferred")
        val short = ProxyIpPortPlan.select(listOf("A"), listOf("A", "B", "C", "D", "E"), cycle - "F", 4, previousPort = "443").result!!
        check(short.port == "2000", "manual: listed order decides between bigger ports that cannot fill")
        val current = mapOf("A" to setOf("443", "8443"), "B" to setOf("8443"), "C" to setOf("9"))
        check(ProxyIpPortPlan.keepOnPort(listOf("A", "B", "C", "Q"), current, "8443") == listOf("A", "B"), "only IPs the source lists on the port are kept; unknown IPs are dropped")
        check(ProxyIpPortPlan.hasCandidateOn(listOf(listOf("C"), listOf("B", "Q")), current, "8443"), "a pool with an IP on the port has a candidate there")
        check(!ProxyIpPortPlan.hasCandidateOn(listOf(listOf("C"), listOf("Q")), current, "8443"), "no IP on the port: no candidate")
        val wait = ProxyIpPortPlan.HOLD_MS
        val hold = ProxyIpPortPlan.settlePort("8443", "443", true, "", 0L, 1000L, false)
        check(hold == ProxyIpPortPlan.Hold("443", "8443", 1000L, wait), "a move nothing forces starts waiting")
        val waiting = ProxyIpPortPlan.settlePort("8443", "443", true, "8443", 1000L, 1000L + wait / 2, false)
        check(waiting == ProxyIpPortPlan.Hold("443", "8443", 1000L, wait - wait / 2), "the wish keeps its start time while it waits")
        val due = ProxyIpPortPlan.settlePort("8443", "443", true, "8443", 1000L, 1000L + wait, false)
        check(due == ProxyIpPortPlan.Hold("8443", ""), "the same port wanted long enough is taken")
        val other = ProxyIpPortPlan.settlePort("2053", "443", true, "8443", 1000L, 1000L + wait, false)
        check(other == ProxyIpPortPlan.Hold("443", "2053", 1000L + wait, wait), "a different wish starts waiting again")
        val future = ProxyIpPortPlan.settlePort("8443", "443", true, "8443", 5000L, 1000L, false)
        check(future == ProxyIpPortPlan.Hold("443", "8443", 1000L, wait), "a start time in the future (the clock moved) starts the wait again")
        check(ProxyIpPortPlan.settlePort("8443", "443", false, "", 0L, 1000L, false) == ProxyIpPortPlan.Hold("8443", ""), "a current port with no candidate left moves at once")
        check(ProxyIpPortPlan.settlePort("8443", "443", true, "", 0L, 1000L, true) == ProxyIpPortPlan.Hold("8443", ""), "a manual run moves at once")
        check(ProxyIpPortPlan.settlePort("8443", null, true, "", 0L, 1000L, false) == ProxyIpPortPlan.Hold("8443", ""), "an unknown current port moves at once")
        check(ProxyIpPortPlan.settlePort("443", "443", true, "8443", 1000L, 2000L, false) == ProxyIpPortPlan.Hold("443", ""), "wanting the current port again clears the wish")
        check(ProxyIpPortPlan.settlePort(null, "443", true, "8443", 1000L, 2000L, false) == ProxyIpPortPlan.Hold(null, ""), "no wish clears the pending port")

        val spreadPorts = mapOf("A" to setOf("443"), "B" to setOf("443", "8443"), "C" to setOf("8443"), "D" to setOf("443"))
        val spread = ProxyIpPortPlan.spread(listOf("US" to listOf("A", "B", "C"), "JP" to listOf("D"), "KR" to listOf("Q")), spreadPorts, "443")
        check(spread == "US 443×2、8443×2；JP 443×1；本次用 443", "the spread lists each country's ports with their candidate counts; unknown IPs and countries are left out")
        check(ProxyIpPortPlan.spread(listOf("US" to listOf("A")), spreadPorts, null) == "US 443×1", "no used port: no tail")
        check(ProxyIpPortPlan.spread(listOf("US" to listOf("Q")), spreadPorts, "443").isEmpty(), "no known port: nothing to show")
        val many = (1..5).associate { "P$it" to setOf("$it") }
        check(ProxyIpPortPlan.spread(listOf("X" to many.keys.toList()), many, null) == "X 1×1、2×1、3×1、4×1 等", "at most four ports per country")
        val countries = (1..7).map { "C$it" to listOf("P1") }
        check(ProxyIpPortPlan.spread(countries, many, null).endsWith("；等 7 个国家") && ProxyIpPortPlan.spread(countries, many, null).split("；").size == 7, "at most six countries")
    }
}
