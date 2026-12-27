package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.CandidateData
import com.github.kr328.clash.service.custom.Plan
import com.github.kr328.clash.service.custom.ProxyIpPreResolved
import com.github.kr328.clash.service.custom.ProxyIpReachBlocks
import com.github.kr328.clash.service.custom.ProxyIpReachLoop
import com.github.kr328.clash.service.custom.ProxyIpReachLoop.Status
import com.github.kr328.clash.service.custom.ProxyIpReachLoop.Verdict
import com.github.kr328.clash.service.custom.ProxyIpReachMemory
import com.github.kr328.clash.service.custom.ProxyIpReachResult
import com.github.kr328.clash.service.custom.ProxyIpResolveCache
import com.github.kr328.clash.service.custom.ProxyIpStagedResolve
import com.github.kr328.clash.service.custom.without

object ProxyIpReachLoopTests { // #180: pre-apply reachability check (pure parts)
    /** A plan that writes the first [count] IPs of each pool that are not excluded. */
    private fun planner(pools: Map<String, List<String>>, count: Int = 1): (Set<String>) -> Map<String, List<String>>? = { excluded ->
        pools.mapValues { (_, pool) -> pool.filter { it !in excluded }.take(count) }
    }

    /** Answers each (key, IP) of a chunk on its own. */
    private fun each(answer: (String, String) -> Verdict): (List<Pair<String, String>>) -> List<Verdict> =
        { chunk -> chunk.map { (key, ip) -> answer(key, ip) } }

    /** The excluded IPs without the country marks. */
    private fun ips(excluded: Set<String>) = excluded.filterTo(HashSet()) { it.first().isDigit() }

    private fun key(modified: Long = 1L) = ProxyIpReachResult.Key(
        "t", "node", ProxyIpResolveCache.Stamp("s", modified, 2L), ProxyIpResolveCache.Stamp("t", 3L, 4L),
    )

    fun run() {
        loop()
        parallelAndCap()
        nodes()
        handoff()
        blocks()
        memory()
        texts()
        portAware()
    }

    private fun loop() {
        check(ProxyIpReachLoop.cap(1) == 6 && ProxyIpReachLoop.cap(2) == 6 && ProxyIpReachLoop.cap(3) == 9, "cap: wanted times three, at least six")

        // everything works: the one IP to write is tested once
        val asked = ArrayList<String>()
        val ok = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"))), each { k, ip ->
            asked += "$k:$ip"
            Verdict.PASS
        })
        check(ok.status == Status.DONE && ok.tested == 1 && ok.failed == 0 && ok.excluded.isEmpty(), "a working IP is tested once")
        check(asked == listOf("US:1.1.1.1"), "candidates the plan does not pick are never tested")

        // an IP kept from the last write is not tested by an automatic run, and is by a manual one (which passes no "before")
        var kept = 0
        val pool = planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2")))
        val keep = ProxyIpReachLoop.run(mapOf("US" to listOf("1.1.1.1")), pool, each { _, _ ->
            kept++
            Verdict.PASS
        })
        check(keep.status == Status.DONE && keep.tested == 0 && kept == 0, "IPs written last time stay untested")
        val manual = ProxyIpReachLoop.run(emptyMap(), pool, each { _, _ -> Verdict.PASS })
        check(manual.tested == 1, "a manual run tests what the plan keeps too")
        val manualDead = ProxyIpReachLoop.run(emptyMap(), pool, each { _, ip -> if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS })
        check(ips(manualDead.excluded) == setOf("1.1.1.1") && manualDead.tested == 2, "a kept IP that is dead is replaced on a manual run")

        // a dead IP is replaced by the next candidate, which is tested in turn
        val replaced = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"))), each { _, ip ->
            if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS
        })
        check(replaced.status == Status.DONE && replaced.tested == 2 && replaced.failed == 1 && ips(replaced.excluded) == setOf("1.1.1.1"), "a dead IP is dropped and the next candidate is tested")

        // a passed IP is not tested again in the next round
        val testedTwice = ArrayList<String>()
        ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3")), count = 2), each { _, ip ->
            testedTwice += ip
            if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS
        })
        check(testedTwice == listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"), "the passed IP of an earlier round is not asked again")

        // a failure that came from the short memory is counted as failed and as remembered
        val known = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2"))), each { _, ip ->
            if (ip == "1.1.1.1") Verdict.FAIL_KNOWN else Verdict.PASS
        })
        check(known.failed == 1 && known.remembered == 1 && known.tested == 2 && ips(known.excluded) == setOf("1.1.1.1"), "a remembered failure counts as failed")

        // a failed plan ends the run
        check(ProxyIpReachLoop.run(emptyMap(), { null }, each { _, _ -> Verdict.PASS }).status == Status.PLAN_FAILED, "no plan, no test")

        // several keys: each key's IPs are tested with their own key
        val keys = ArrayList<String>()
        ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("2.2.2.2"))), each { k, _ ->
            keys += k
            Verdict.PASS
        })
        check(keys == listOf("US", "JP"), "every key is tested with its own key")
    }

    private fun parallelAndCap() {
        // the IPs of one round are asked three at a time
        val chunks = ArrayList<Int>()
        val seven = (1..7).map { "$it.1.1.1" }
        val all = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to seven), count = 7)) { chunk ->
            chunks += chunk.size
            chunk.map { Verdict.PASS }
        }
        check(chunks == listOf(3, 3, 1) && all.tested == 7 && all.status == Status.DONE, "chunks of at most three")

        // a blocking answer ends the run and names the reason
        val screen = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1")))) { chunk -> chunk.map { Verdict.BLOCKED_SCREEN } }
        check(screen.status == Status.UNTESTABLE && screen.blocker == Verdict.BLOCKED_SCREEN, "a blocking answer ends the run")
        val short = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1")))) { emptyList() }
        check(short.status == Status.UNTESTABLE && short.blocker == Verdict.BLOCKED_NO_ANSWER, "a missing answer is no answer")

        // all dead: stops at the limit
        val dead = (1..20).map { "$it.$it.0.0" }
        val capped = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to dead)), each { _, _ -> Verdict.FAIL })
        check(capped.status == Status.DONE && capped.tested == 6 && capped.failed == 6 && "!US" in capped.excluded, "the test limit marks a dead country unavailable")
        val cappedMore = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to dead), count = 4), each { _, _ -> Verdict.FAIL })
        check(cappedMore.tested == 12 && "!US" in cappedMore.excluded, "four wanted: twelve tests at most")
        val partly = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to dead), count = 2), each { _, ip -> if (ip == "1.1.0.0") Verdict.PASS else Verdict.FAIL })
        check(partly.status == Status.CAPPED && partly.tested == 6 && "!US" !in partly.excluded, "some work but too few within the limit: nothing is written")
        backup()
    }

    /** #180: the backup country has its own limit and is reached when every tested IP of the chosen one fails. */
    private fun backup() {
        val us = (1..20).map { "$it.1.0.0" }
        val jp = listOf("9.9.9.1", "9.9.9.2")
        var standIn = false
        val plan: (Set<String>) -> Map<String, List<String>>? = { excluded ->
            standIn = "!US" in excluded
            mapOf("US" to (if (standIn) jp else us.filter { it !in excluded }).take(2))
        }
        val view = ProxyIpReachLoop.PortView({ _, ip -> ip }, { false }, { if (standIn) "JP" else it })
        val out = ProxyIpReachLoop.runWith(emptyMap(), plan, view, each { _, ip -> if (ip in jp) Verdict.PASS else Verdict.FAIL })
        check(out.status == Status.DONE && out.tested == 8 && out.failed == 6, "six dead US, then the two backup IPs")

        val data = CandidateData(mapOf("US" to listOf("1.1.1.1"), "JP" to jp), emptyMap(), emptyMap(), 0, emptyList(), 0, 0, 0, 0, 0, setOf("US"))
        val gone = data.without(setOf("!US"))
        check(gone.ips["US"].orEmpty().isEmpty() && gone.ips["JP"] == jp && gone.incompleteCountries.isEmpty(), "an unavailable country is empty, not incomplete")
        val noPass = data.without(setOf("1.1.1.1", "?US"))
        check(noPass.ips["US"].orEmpty().isEmpty() && noPass.incompleteCountries.isEmpty(), "all known IPs dead: the pool is no longer protected")
    }

    private fun nodes() {
        val scan = ProxyServerScanner.scan(
            "proxies:\n  - name: US-1\n    server: us1.example.com\n    port: 443\n  - name: JP-1\n    server: jp1.example.com.\n    port: 443\n",
        )
        val server = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Server)
        check(ProxyIpReachLoop.testNode(server, "US-1", scan) == "US-1", "server mode: the key is the node")
        check(ProxyIpReachLoop.testNode(server, "XX-9", scan) == null, "server mode: a node that is not there cannot be tested")
        val auto = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts, hostsDomain = "JP-1")
        check(ProxyIpReachLoop.testNode(auto, "JP", scan) == "JP-1", "automatic hosts: the followed node")
        check(ProxyIpReachLoop.testNode(auto.copy(hostsDomain = "gone"), "JP", scan) == null, "automatic hosts: a followed node that is gone cannot be tested")
        check(ProxyIpReachLoop.testNode(auto.copy(hostsDomain = "jp1.example.com"), "JP", scan) == null, "hosts mode: a server name is not a node name, only the followed node is tested")

        // the failed IPs leave every pool
        val data = CandidateData(
            mapOf("US" to listOf("1.1.1.1", "2.2.2.2"), "JP" to listOf("2.2.2.2", "3.3.3.3")), emptyMap(), emptyMap(),
            0, emptyList(), 0, 0, 0, 0, 0, emptySet(),
        )
        check(data.without(emptySet()) === data, "nothing excluded: the same candidates")
        check(data.without(setOf("2.2.2.2")).ips == mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("3.3.3.3")), "an excluded IP leaves every pool")

        check(Plan("t", server, "r").ports.isEmpty(), "a plan without ports names none")
        check(Plan("t", server, "r", ports = mapOf("US" to "443")).ports["US"] == "443", "a plan names the port per country")
    }

    private fun handoff() {
        val result = ProxyIpReachResult(key(), setOf("1.1.1.1"), 2, 1)
        val pre = ProxyIpPreResolved(reach = listOf(result))
        check(pre.takeReach(key()) === result, "the same target, node and stamps: the result is used")
        check(pre.takeReach(key(modified = 9L)) == null, "source modified meanwhile: no result, the run is not applied")
        check(pre.takeReach(key().copy(hostsDomain = "other")) == null, "another followed node: no result")
        check(ProxyIpPreResolved.NONE.takeReach(key()) == null, "NONE holds no result")
        check(pre.complete, "a check alone makes a preview reusable by the next apply")
        check((pre + ProxyIpPreResolved.NONE).takeReach(key()) === result, "plus keeps the results")
        val blocked = ProxyIpReachResult(key(), blocked = Verdict.BLOCKED_CORE)
        check(ProxyIpPreResolved(reach = listOf(blocked)).takeReach(key())?.blocked == Verdict.BLOCKED_CORE, "a blocked result carries its reason")

        // the switch turns staging off and is off by default
        val staged = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts)
        check(ProxyIpStagedResolve.eligible(staged, false) && !ProxyIpStagedResolve.eligible(staged.copy(reachCheck = true), false), "the check resolves the whole pool")
        check(!staged.reachCheck, "the switch is off by default")
    }

    private fun blocks() {
        val blockers = listOf(
            Verdict.BLOCKED_CORE, Verdict.BLOCKED_OFFLINE, Verdict.BLOCKED_SCREEN,
            Verdict.BLOCKED_NODE_MISSING, Verdict.BLOCKED_NO_NODE, Verdict.BLOCKED_NO_ANSWER,
        )
        check(blockers.all { ProxyIpReachBlocks.message(it, "n").contains("本次不应用") }, "every reason says nothing is written")
        check(blockers.map { ProxyIpReachBlocks.message(it, "n") }.toSet().size == blockers.size, "every reason has its own words")
        check(ProxyIpReachBlocks.message(Verdict.BLOCKED_NODE_MISSING, "香港 1").contains("香港 1"), "the missing node is named")
        check(ProxyIpReachBlocks.message(Verdict.PASS, "") == "", "no message for a normal answer")
        check(blockers.filter { ProxyIpReachBlocks.waits(it) } ==
            listOf(Verdict.BLOCKED_CORE, Verdict.BLOCKED_OFFLINE, Verdict.BLOCKED_SCREEN, Verdict.BLOCKED_NODE_MISSING), "waiting reasons are redone later")
        check(blockers.filter { ProxyIpReachBlocks.sticky(it) } == listOf(Verdict.BLOCKED_SCREEN), "only the screen mark survives a re-run")
    }

    private fun memory() {
        var now = 0L
        val memory = ProxyIpReachMemory({ now })
        val k = ProxyIpReachMemory.key("US-1", "1.1.1.1", "443")
        check(k == "US-1|1.1.1.1|443" && k != ProxyIpReachMemory.key("US-1", "1.1.1.1", ""), "node, IP and port make the key")
        check(!memory.isFailed(k), "nothing is remembered at first")
        memory.markFailed(k)
        check(memory.isFailed(k), "a failure is remembered")
        now = ProxyIpReachMemory.TTL_MS - 1
        check(memory.isFailed(k), "still remembered just before five minutes")
        now = ProxyIpReachMemory.TTL_MS
        check(!memory.isFailed(k), "forgotten after five minutes")
        memory.markFailed(k)
        memory.clear()
        check(!memory.isFailed(k), "clear forgets everything")

        // a renewed failure lives five minutes from the renewal; the oldest entry goes first when full
        now = 0L
        memory.markFailed(k)
        now = 200_000L
        memory.markFailed(k)
        now = 400_000L
        check(memory.isFailed(k), "a renewed failure lasts five minutes from the renewal")
        memory.clear()
        for (i in 1..ProxyIpReachMemory.MAX_ENTRIES + 1) memory.markFailed("k$i")
        check(!memory.isFailed("k1") && memory.isFailed("k2") && memory.isFailed("k${ProxyIpReachMemory.MAX_ENTRIES + 1}"), "the oldest entry makes room")
    }

    private fun texts() {
        check(ProxyIpResultText.reachNote(3, 0) == "经节点测试 3 个 IP，均通", "result text: all passed")
        check(ProxyIpResultText.reachNote(3, 1) == "经节点测试 3 个 IP，1 个不通", "result text: one failed")
        check(ProxyIpResultText.reachNote(3, 1, 1).contains("沿用 5 分钟内的不通记录"), "result text: names the remembered failures")
        check(ProxyIpResultText.reachCapped(6, 6).contains("本次不应用"), "result text: limit reached writes nothing")
        check(ProxyIpResultText.REACH_NOT_TESTED.contains("本次不应用"), "result text: no matching check writes nothing")
        check(ProxyIpHistory.excludedLine(emptySet()) == "", "history: no line when nothing was dropped")
        check(ProxyIpHistory.excludedLine(linkedSetOf("1.1.1.1", "2.2.2.2")) == "排除不通的 IP：1.1.1.1, 2.2.2.2", "history: the dropped IPs")
        check(
            ProxyIpHistory.excludedLine(linkedSetOf("1.1.1.1", "2.2.2.2", "3.3.3.3", "4.4.4.4", "5.5.5.5")) == "排除不通的 IP：1.1.1.1, 2.2.2.2, 3.3.3.3 等 5 个",
            "history: at most three IPs are named",
        )
    }

    /** #180: with ports written, a failure and a pass count only for the port they were tested with. */
    private fun portAware() {
        val tag = ProxyIpReachLoop.PortView({ _, ip -> "$ip:443" }, { false })
        val plan: (Set<String>) -> Map<String, List<String>>? = { excluded ->
            mapOf("US" to listOf("1.1.1.1", "2.2.2.2").filter { "$it:443" !in excluded }.take(1))
        }
        val tested = ArrayList<String>()
        val out = ProxyIpReachLoop.runWith(emptyMap(), plan, tag, each { _, ip ->
            tested += ip
            if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS
        })
        check(ips(out.excluded) == setOf("1.1.1.1:443") && out.failed == 1 && tested == listOf("1.1.1.1", "2.2.2.2"), "a failure is recorded with its port and the next candidate is tested")

        var moved = 0
        val movedView = ProxyIpReachLoop.PortView({ _, ip -> "$ip:8443" }, { true })
        ProxyIpReachLoop.runWith(mapOf("US" to listOf("1.1.1.1")), { mapOf("US" to listOf("1.1.1.1")) }, movedView, each { _, _ ->
            moved++
            Verdict.PASS
        })
        check(moved == 1, "a moved port tests the IPs written before again")
        var kept = 0
        ProxyIpReachLoop.runWith(mapOf("US" to listOf("1.1.1.1")), { mapOf("US" to listOf("1.1.1.1")) }, ProxyIpReachLoop.PortView.NONE, each { _, _ ->
            kept++
            Verdict.PASS
        })
        check(kept == 0, "the same port: the IPs written before are not tested")

        val data = CandidateData(
            mapOf("US" to listOf("1.1.1.1", "2.2.2.2")), mapOf("1.1.1.1" to setOf("443", "8443"), "2.2.2.2" to setOf("443")), emptyMap(),
            0, emptyList(), 0, 0, 0, 0, 0, emptySet(),
        )
        val cut = data.without(setOf("1.1.1.1:443"))
        check(cut.ips == data.ips && cut.sourcePorts == mapOf("1.1.1.1" to setOf("8443"), "2.2.2.2" to setOf("443")), "an IP that failed with one port stays a candidate of its other ports")
        val both = data.without(setOf("1.1.1.1:443", "1.1.1.1:8443", "2.2.2.2"))
        check(both.ips == mapOf("US" to emptyList<String>()) && both.sourcePorts["1.1.1.1"].orEmpty().isEmpty(), "an IP with every port failed is no candidate; a plain entry removes the IP too")
    }
}
