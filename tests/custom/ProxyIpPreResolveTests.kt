package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.DomainResolution
import com.github.kr328.clash.service.custom.ProxyIpPreResolved
import com.github.kr328.clash.service.custom.ProxyIpResolveCache
import com.github.kr328.clash.service.custom.ProxyIpSourceDomains

object ProxyIpPreResolveTests { // #180: resolve before the apply lock
    fun run() {
        val scan = ProxyServerScanner.scan(
            "proxies:\n" +
                "  - name: US-1\n    server: Us1.Example.com\n    port: 443\n" +
                "  - name: US-2\n    server: 8.8.8.8\n    port: 443\n" +
                "  - name: JP-1\n    server: jp1.example.com\n    port: 443\n",
        )
        check(scan.nodes.size == 3, "sample source has three nodes")
        check(ProxyIpSourceDomains.of(scan, setOf("US"), null) == setOf("us1.example.com"), "only domain servers of the wanted country, lower case; an IP is not a domain")
        check(ProxyIpSourceDomains.of(scan, setOf("US", "JP"), null).toList() == listOf("us1.example.com", "jp1.example.com"), "domains keep node order")
        check(ProxyIpSourceDomains.of(scan, emptySet(), null).isEmpty(), "no country selected: no domain")
        val matches = scan.nodes.map { ProxyCountryMatcher.match(it.name) }
        check(ProxyIpSourceDomains.of(scan, setOf("US"), matches) == ProxyIpSourceDomains.of(scan, setOf("US"), null), "precomputed matches give the same domains")

        check(ProxyIpSourceDomains.isDomain("a.b") && ProxyIpSourceDomains.isDomain("jp1.example.com"), "plain domains are domains")
        check(!ProxyIpSourceDomains.isDomain("1.2.3.4") && !ProxyIpSourceDomains.isDomain("::1"), "IP literals are not domains")
        check(!ProxyIpSourceDomains.isDomain("a") && !ProxyIpSourceDomains.isDomain("-a.example.com") && !ProxyIpSourceDomains.isDomain("a b.com"), "malformed names are not domains")

        val stamp = ProxyIpResolveCache.Stamp("src", 1L, 2L)
        val ok = DomainResolution(mapOf("a.example" to listOf("1.1.1.1")), 0, 0, emptySet())
        val failed = DomainResolution(emptyMap(), 0, 1, setOf("b.example"))
        val pre = ProxyIpPreResolved(listOf(ProxyIpPreResolved.Item("t1", stamp, setOf("a.example"), ok)))
        check(pre.take("t1", stamp, setOf("a.example")) === ok, "same target, stamp and domains: the earlier resolution is used")
        check(pre.take("t2", stamp, setOf("a.example")) == null, "another target gets nothing")
        check(pre.take("t1", stamp.copy(modified = 9L), setOf("a.example")) == null, "source modified meanwhile: resolve again")
        check(pre.take("t1", stamp.copy(length = 9L), setOf("a.example")) == null, "source length changed meanwhile: resolve again")
        check(pre.take("t1", stamp, setOf("a.example", "c.example")) == null, "different domains (e.g. another node was chosen): resolve again")
        check(pre.take("t1", null, setOf("a.example")) == null, "no stamp: never reused")
        check(ProxyIpPreResolved.NONE.take("t1", stamp, setOf("a.example")) == null, "NONE holds nothing")

        val both = pre + ProxyIpPreResolved(listOf(ProxyIpPreResolved.Item("t1", stamp, setOf("b.example"), failed)))
        check(both.take("t1", stamp, setOf("b.example")) === failed, "a failed resolution is handed over once like a fresh one (no second 30 s wait)")
        check(both.take("t1", stamp, setOf("a.example")) === ok, "combined batches keep every item")
    }
}
