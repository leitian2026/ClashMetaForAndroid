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
        check(firstChoosesOtherPort.port == "2980" && firstChoosesOtherPort.selected == listOf("B", "C"), "first IP determines port 2980 and selects B,C")

        val shortage = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B", "C"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("2980")),
            count = 3,
        ).result!!
        check(shortage.selected == listOf("A", "B") && shortage.shortage == 1, "same-port shortage writes every matching candidate")
        check(shortage.message == "同端口候选不足，本次写入 2 个（端口 443）", "same-port shortage has explicit message")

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
        check(conflictingFirst.result?.selected == listOf("B") && conflictingFirst.result?.port == "443", "IPs with conflicting source ports are skipped before choosing the first IP")

        val nothingUsable = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B"),
            sourcePorts = mapOf("A" to setOf("443", "2980")),
            count = 1,
        )
        check(nothingUsable.result == null && nothingUsable.error != null, "no unique-port IP skips only this country")

        val conflictingOther = ProxyIpPortPlan.select(
            previous = emptyList(),
            candidates = listOf("A", "B", "C"),
            sourcePorts = mapOf("A" to setOf("443"), "B" to setOf("443", "2980"), "C" to setOf("443")),
            count = 3,
        ).result!!
        check(conflictingOther.selected == listOf("A", "C"), "other IPs with conflicting ports are excluded")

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
        check(rotateBack.port == "2980" && nextRound.port == "443", "rotateBack/nextRound ports 2980/443")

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

        val stablePort = ProxyIpPortPlan.select(listOf("B", "A"), listOf("A", "B", "C"), mapOf("A" to setOf("443"), "B" to setOf("443"), "C" to setOf("443")), 2, keepPrevious = true).result!!
        check(stablePort.selected == listOf("B", "A"), "keepPrevious retains usable IPs")
        val vanishedPort = ProxyIpPortPlan.select(listOf("A", "B"), listOf("B", "C", "D"), mapOf("B" to setOf("443"), "C" to setOf("443"), "D" to setOf("443")), 2, keepPrevious = true).result!!
        check(vanishedPort.selected == listOf("B", "C") && vanishedPort.port == "443", "keepPrevious replaces only the vanished IP in the port group")
    }
}
