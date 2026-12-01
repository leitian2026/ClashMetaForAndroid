package com.github.kr328.clash.common.custom

/** CUSTOM #180: resolves automatic-mode countries per selected target node. */
object ProxyIpNodeCountries {
    fun countriesFor(rule: ProxyIpSourceRule, nodeName: String): Set<String> =
        rule.nodeCountries[nodeName] ?: rule.selectedCountries.toSet()

    fun summary(countries: Set<String>): String =
        when {
            countries.isEmpty() -> "不选择国家"
            countries.size == 1 -> countries.first()
            else -> countries.sorted().joinToString("、")
        }
}
