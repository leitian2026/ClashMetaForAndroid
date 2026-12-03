package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.DomainResolution
import com.github.kr328.clash.service.custom.ProxyIpSourceDomains
import com.github.kr328.clash.service.custom.ProxyIpStagedResolve

object ProxyIpStagedResolveTests { // #180: staged resolve for automatic runs
    private fun dom(name: String) = ProxyIpStagedResolve.Item(name, null)
    private fun lit(ip: String) = ProxyIpStagedResolve.Item(null, ip)

    /** Answers every domain "dN" with "N.N.N.N" unless it is listed as dead; remembers every batch it was asked. */
    private class Fake(private val dead: Set<String> = emptySet()) {
        val asked = ArrayList<Set<String>>()
        fun resolve(batch: Set<String>): DomainResolution {
            asked += batch
            val ok = batch.filter { it !in dead }.associateWith { listOf(it.removePrefix("d") + "." + it.removePrefix("d") + ".0.0") }
            val failed = batch.filter { it in dead }.toSet()
            return DomainResolution(ok, 0, failed.size, failed)
        }
    }

    private fun ip(n: Int) = "$n.$n.0.0"

    fun run() {
        val domains = (1..10).map { dom("d$it") }

        val hosts = ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Hosts)
        check(ProxyIpStagedResolve.eligible(hosts, false), "automatic hosts run is staged")
        check(!ProxyIpStagedResolve.eligible(hosts, true), "manual run resolves in full")
        check(!ProxyIpStagedResolve.eligible(hosts.copy(applyPort = true), false), "port-aware run resolves in full")
        check(!ProxyIpStagedResolve.eligible(ProxyIpSourceRule("s", "t", ProxyIpSourceRule.Mode.Server), false), "server mode resolves in full")

        val fresh = Fake()
        val a = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, emptyList(), 2)), 3, fresh::resolve)
        check(fresh.asked.size == 1 && fresh.asked[0] == setOf("d1", "d2"), "the first batch asks only as many domains as IPs are wanted (2), not a whole batch of 3")
        check(a.resolved.keys == setOf("d1", "d2") && a.unresolved.isEmpty() && a.failed == 0, "only the asked domains are resolved")

        val keep = Fake()
        ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, listOf(ip(5)), 1)), 3, keep::resolve)
        check(keep.asked.size == 3 && keep.asked[0] == setOf("d1") && keep.asked[1] == setOf("d2", "d3", "d4") && keep.asked[2] == setOf("d5", "d6", "d7"), "a previous IP further down is searched for batch by batch after a small first batch, then it stops")

        val gone = Fake()
        val full = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, listOf("9.9.9.9"), 1)), 3, gone::resolve)
        check(gone.asked.size == 4 && full.resolved.size == 10, "a previous IP that vanished makes the whole pool resolve (nothing left to find it in)")
        check(full.unresolved.isEmpty() && !full.queryFailed, "a full pass without failures reports nothing unresolved")

        val literal = Fake()
        val l = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(listOf(lit("1.2.3.4")) + domains, emptyList(), 1)), 3, literal::resolve)
        check(literal.asked.isEmpty() && l.resolved.isEmpty(), "a literal IP that is enough costs no query")

        val dead = Fake(dead = setOf("d1", "d2", "d3"))
        val d = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, emptyList(), 1)), 3, dead::resolve)
        check(dead.asked.size == 2 && dead.asked[0] == setOf("d1") && d.resolved.keys == setOf("d4"), "dead domains do not count: the next batch is asked")
        check(d.unresolved == setOf("d1", "d2", "d3") && d.failed == 3, "dead domains are reported as unresolved")

        val twoCountries = Fake()
        val a2 = ProxyIpStagedResolve.Need(listOf(dom("d1"), dom("d2")), emptyList(), 1)
        val b2 = ProxyIpStagedResolve.Need(listOf(dom("d3"), dom("d4")), listOf(ip(4)), 1)
        ProxyIpStagedResolve.run(listOf(a2, b2), 1, twoCountries::resolve)
        check(twoCountries.asked == listOf(setOf("d1", "d3"), setOf("d4")), "each country asks for its own next domains; a covered country asks no more")

        val notLoaded = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, emptyList(), 1)), 3) { batch ->
            DomainResolution(emptyMap(), batch.size, 0, batch)
        }
        check(notLoaded.skipped == 10 && notLoaded.unresolved.size == 10, "a core that is not loaded ends the stages; the rest counts as skipped and unresolved")

        val broken = Fake()
        val failedQuery = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, listOf("9.9.9.9"), 1)), 3) { batch ->
            broken.asked += batch
            DomainResolution(emptyMap(), 0, batch.size, batch, queryFailed = true)
        }
        check(broken.asked.size == 1 && failedQuery.queryFailed, "a failed query ends the stages after one wait, not one per batch")
        check(failedQuery.unresolved.size == 10 && failedQuery.skipped == 0, "the rest of an uncovered country is unresolved, so its previous values are kept")

        val coveredBeforeFail = ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, emptyList(), 1)), 3) { batch ->
            DomainResolution(mapOf("d1" to listOf(ip(1))), 0, batch.size - 1, batch - "d1", queryFailed = true)
        }
        check(coveredBeforeFail.unresolved.isEmpty(), "a country that is covered adds nothing from the rest")

        val wide = Fake()
        ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, listOf(ip(1), ip(2), ip(3)), 1)), 8, wide::resolve)
        check(wide.asked[0] == setOf("d1", "d2", "d3"), "the first batch is as large as the IPs written last time when that is more than wanted")
        val capped = Fake()
        ProxyIpStagedResolve.run(listOf(ProxyIpStagedResolve.Need(domains, emptyList(), 20)), 4, capped::resolve)
        check(capped.asked[0].size == 4, "the first batch never exceeds the batch size")

        val gapNeed = ProxyIpStagedResolve.Need(listOf(dom("x1"), dom("x2"), dom("x3")), emptyList(), 1)
        val onlyX2 = mapOf("x2" to listOf(ip(2)))
        check(!ProxyIpStagedResolve.satisfied(gapNeed, onlyX2, setOf("x2")), "a pool behind a domain not asked yet is not trusted")
        check(ProxyIpStagedResolve.nextBatch(listOf(gapNeed), onlyX2, setOf("x2"), 2) == listOf("x1", "x3"), "the gap is closed in node order")
        check(ProxyIpStagedResolve.satisfied(gapNeed, onlyX2 + ("x1" to emptyList<String>()), setOf("x1", "x2")), "once the leading domains are known the pool counts")

        val sample = ProxyServerScanner.scan(
            "proxies:\n" +
                "  - name: US-1\n    server: Us1.Example.com\n    port: 443\n" +
                "  - name: US-2\n    server: 8.8.8.8\n    port: 443\n" +
                "  - name: JP-1\n    server: jp1.example.com\n    port: 443\n" +
                "  - name: US-3\n    server: ::1\n    port: 443\n",
        )
        val needs = ProxyIpSourceDomains.needs(sample, setOf("US", "JP"), null, mapOf("US" to listOf("8.8.8.8")), 2) { it == "8.8.8.8" }
        check(needs.size == 2, "one need per selected country")
        check(needs[0].order.map { it.domain to it.literal } == listOf("us1.example.com" to null, null to "8.8.8.8"), "pool entries keep node order: lower-case domain, literal IP; an IPv6 literal is neither")
        check(needs[0].previous == listOf("8.8.8.8") && needs[0].count == 2 && needs[1].previous.isEmpty(), "previous IPs and count are carried per country")
        check(needs[1].order.map { it.domain } == listOf("jp1.example.com"), "another country gets its own entries")
    }
}
