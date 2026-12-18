package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner

object ProxyIpNodeCountriesTests {
    fun run() {
        val base = ProxyIpSourceRule("source", "target", ProxyIpSourceRule.Mode.Server,
            selectedCountries = listOf("US", "JP"))
        check(ProxyIpNodeCountries.countriesFor(base, "node-a").isEmpty(),
            "node without a hand-picked country gets none, rule selection is no fallback")
        val overridden = base.copy(nodeCountries = mapOf("node-a" to setOf("DE", "FR")))
        check(ProxyIpNodeCountries.countriesFor(overridden, "node-a") == setOf("DE", "FR"),
            "node countries use explicit selection")
        val emptyOverride = base.copy(nodeCountries = mapOf("node-a" to emptySet()))
        check(ProxyIpNodeCountries.countriesFor(emptyOverride, "node-a").isEmpty(),
            "empty node override is distinct from fallback")
        val scan = ProxyServerScanner.scan(
            "proxies:\n  - name: A\n    server: shared.example\n  - name: B\n    server: Shared.Example.\n  - name: C\n    server: other.example\n  - name: D\n    server: shared.example\n",
        )
        val picks = base.copy(mode = ProxyIpSourceRule.Mode.Hosts, nodeCountries = mapOf("A" to setOf("US")))
        check(ProxyIpNodeCountries.effective(picks, "A", scan) == setOf("US"), "a node's own entry is used")
        check(ProxyIpNodeCountries.effective(picks, "B", scan) == setOf("US"), "a node without an entry uses the node with the same server, ignoring case and a trailing dot")
        check(ProxyIpNodeCountries.inheritedFrom(picks, "B", scan.nodes) == "A", "the donor is named")
        check(ProxyIpNodeCountries.inheritedFrom(picks, "A", scan.nodes) == null, "a node with its own entry has no donor")
        check(ProxyIpNodeCountries.effective(picks, "C", scan).isEmpty(), "another server: nothing is inherited")
        check(ProxyIpNodeCountries.effective(picks, "missing", scan).isEmpty(), "a node that is not in the config inherits nothing")
        check(ProxyIpNodeCountries.effective(picks.copy(nodeCountries = picks.nodeCountries + ("B" to emptySet())), "B", scan).isEmpty(),
            "an empty entry of its own means none and is not replaced by the donor's")
        check(ProxyIpNodeCountries.inheritedFrom(picks.copy(nodeCountries = mapOf("D" to setOf("JP"), "A" to setOf("US"))), "B", scan.nodes) == "A",
            "the first donor in config order wins")
        check(ProxyIpNodeCountries.effective(picks.copy(nodeCountries = mapOf("A" to emptySet(), "D" to setOf("JP"))), "B", scan) == setOf("JP"),
            "a donor with no countries is skipped")
        check(ProxyIpNodeCountries.inheritedFrom(mapOf("A" to setOf("US")), "B", scan.nodes) == "A", "the page's unsaved picks work the same way")
        check(ProxyIpNodeCountries.summary(emptySet()) == "不选择国家",
            "empty summary")
        check(ProxyIpNodeCountries.summary(setOf("US")) == "US",
            "single country summary")
        check(ProxyIpNodeCountries.summary(setOf("US", "JP")) == "JP、US",
            "multiple country summary sorted")
    }
}
