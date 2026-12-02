package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceRule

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
        check(ProxyIpNodeCountries.summary(emptySet()) == "不选择国家",
            "empty summary")
        check(ProxyIpNodeCountries.summary(setOf("US")) == "US",
            "single country summary")
        check(ProxyIpNodeCountries.summary(setOf("US", "JP")) == "JP、US",
            "multiple country summary sorted")
    }
}
