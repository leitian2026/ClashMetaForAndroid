package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.CandidateData
import com.github.kr328.clash.service.custom.ProxyIpPreResolved
import com.github.kr328.clash.service.custom.ProxyIpReachLoop
import com.github.kr328.clash.service.custom.ProxyIpReachLoop.Status
import com.github.kr328.clash.service.custom.ProxyIpReachLoop.Verdict
import com.github.kr328.clash.service.custom.ProxyIpReachResult
import com.github.kr328.clash.service.custom.ProxyIpResolveCache
import com.github.kr328.clash.service.custom.ProxyIpStagedResolve
import com.github.kr328.clash.service.custom.without

object ProxyIpReachLoopTests { // #180: pre-apply reachability check (pure parts)
    /** A plan that writes the first [count] IPs of each pool that are not excluded. */
    private fun planner(pools: Map<String, List<String>>, count: Int = 1): (Set<String>) -> Map<String, List<String>>? = { excluded ->
        pools.mapValues { (_, pool) -> pool.filter { it !in excluded }.take(count) }
    }

    private fun key(modified: Long = 1L) = ProxyIpReachResult.Key(
        "t", "node", ProxyIpResolveCache.Stamp("s", modified, 2L), ProxyIpResolveCache.Stamp("t", 3L, 4L),
    )

    fun run() {
        check(ProxyIpReachLoop.cap(1) == 6 && ProxyIpReachLoop.cap(2) == 6 && ProxyIpReachLoop.cap(3) == 9, "cap: wanted times three, at least six")

        // everything works: the one IP to write is tested once
        val asked = ArrayList<String>()
        val ok = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3")))) { k, ip ->
            asked += "$k:$ip"
            Verdict.PASS
        }
        check(ok.status == Status.DONE && ok.tested == 1 && ok.failed == 0 && ok.excluded.isEmpty(), "a working IP is tested once")
        check(asked == listOf("US:1.1.1.1"), "candidates the plan does not pick are never tested")

        // an IP kept from the last write is not tested
        var kept = 0
        val keep = ProxyIpReachLoop.run(mapOf("US" to listOf("1.1.1.1")), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2")))) { _, _ ->
            kept++
            Verdict.PASS
        }
        check(keep.status == Status.DONE && keep.tested == 0 && kept == 0, "IPs written last time stay untested")

        // a dead IP is replaced by the next candidate, which is tested in turn
        val replaced = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3")))) { _, ip ->
            if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS
        }
        check(replaced.status == Status.DONE && replaced.tested == 2 && replaced.failed == 1 && replaced.excluded == setOf("1.1.1.1"), "a dead IP is dropped and the next candidate is tested")

        // a passed IP is not tested again in the next round
        val testedTwice = ArrayList<String>()
        ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1", "2.2.2.2", "3.3.3.3")), count = 2)) { _, ip ->
            testedTwice += ip
            if (ip == "1.1.1.1") Verdict.FAIL else Verdict.PASS
        }
        check(testedTwice == listOf("1.1.1.1", "2.2.2.2", "3.3.3.3"), "the passed IP of an earlier round is not asked again")

        // an untestable answer ends the run
        val blocked = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1")))) { _, _ -> Verdict.UNTESTABLE }
        check(blocked.status == Status.UNTESTABLE, "an untestable answer ends the run")

        // a failed plan ends the run
        check(ProxyIpReachLoop.run(emptyMap(), { null }) { _, _ -> Verdict.PASS }.status == Status.PLAN_FAILED, "no plan, no test")

        // all dead: stops at the limit
        val dead = (1..20).map { "$it.$it.0.0" }
        val capped = ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to dead))) { _, _ -> Verdict.FAIL }
        check(capped.status == Status.CAPPED && capped.tested == 6 && capped.failed == 6, "the test limit stops a pool of dead IPs")

        // several keys: each key's IPs are tested through its own key
        val keys = ArrayList<String>()
        ProxyIpReachLoop.run(emptyMap(), planner(mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("2.2.2.2")))) { k, _ ->
            keys += k
            Verdict.PASS
        }
        check(keys == listOf("US", "JP"), "every key is tested with its own key")

        // the node the IPs of a key are tested through
        val scan = ProxyServerScanner.scan(
            "proxies:\n  - name: US-1\n    server: us1.example.com\n    port: 443\n  - name: JP-1\n    server: jp1.example.com.\n    port: 443\n",
        )
        val server = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Server)
        check(ProxyIpReachLoop.testNode(server, "US-1", scan) == "US-1", "server mode: the key is the node")
        check(ProxyIpReachLoop.testNode(server, "XX-9", scan) == null, "server mode: a node that is not there cannot be tested")
        val auto = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts, hostsDomain = "JP-1", hostsAutoTarget = true)
        check(ProxyIpReachLoop.testNode(auto, "JP", scan) == "JP-1", "automatic hosts: the followed node")
        check(ProxyIpReachLoop.testNode(auto.copy(hostsDomain = "gone"), "JP", scan) == null, "automatic hosts: a followed node that is gone cannot be tested")
        val hosts = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts, hostsDomain = "JP1.Example.com")
        check(ProxyIpReachLoop.testNode(hosts, "JP", scan) == "JP-1", "hosts key: the first node with that server, ignoring case and a trailing dot")
        check(ProxyIpReachLoop.testNode(hosts.copy(hostsDomain = "other.example.com"), "JP", scan) == null, "hosts key nobody uses: nothing to test through")

        // the failed IPs leave every pool
        val data = CandidateData(
            mapOf("US" to listOf("1.1.1.1", "2.2.2.2"), "JP" to listOf("2.2.2.2", "3.3.3.3")), emptyMap(), emptyMap(),
            0, emptyList(), 0, 0, 0, 0, 0, emptySet(),
        )
        check(data.without(emptySet()) === data, "nothing excluded: the same candidates")
        check(data.without(setOf("2.2.2.2")).ips == mapOf("US" to listOf("1.1.1.1"), "JP" to listOf("3.3.3.3")), "an excluded IP leaves every pool")

        // handing the result to the locked step
        val result = ProxyIpReachResult(key(), setOf("1.1.1.1"), 2, 1)
        val pre = ProxyIpPreResolved(reach = listOf(result))
        check(pre.takeReach(key()) === result, "the same target, node and stamps: the result is used")
        check(pre.takeReach(key(modified = 9L)) == null, "source modified meanwhile: no result, the run is not applied")
        check(pre.takeReach(key().copy(hostsDomain = "other")) == null, "another followed node: no result")
        check(ProxyIpPreResolved.NONE.takeReach(key()) == null, "NONE holds no result")
        check(pre.complete, "a check alone makes a preview reusable by the next apply")
        check((pre + ProxyIpPreResolved.NONE).takeReach(key()) === result, "plus keeps the results")

        // the switch turns staging off
        val staged = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts)
        check(ProxyIpStagedResolve.eligible(staged, false) && !ProxyIpStagedResolve.eligible(staged.copy(reachCheck = true), false), "the check resolves the whole pool")
        check(!ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts).reachCheck, "the switch is off by default")

        check(ProxyIpResultText.reachNote(3, 0) == "经节点测试 3 个 IP，均通", "result text: all passed")
        check(ProxyIpResultText.reachNote(3, 1) == "经节点测试 3 个 IP，1 个不通", "result text: one failed")
        check(ProxyIpResultText.reachCapped(6, 6).contains("本次不应用"), "result text: limit reached writes nothing")
    }
}
