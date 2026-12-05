package com.github.kr328.clash.common.custom

/** CUSTOM #180: resolves automatic-mode countries per selected target node; only a hand-picked entry counts, there is no fallback. */
object ProxyIpNodeCountries {
    fun countriesFor(rule: ProxyIpSourceRule, nodeName: String): Set<String> =
        rule.nodeCountries[nodeName] ?: emptySet()

    fun summary(countries: Set<String>, label: (String) -> String = { it }): String =
        when {
            countries.isEmpty() -> "不选择国家"
            countries.size == 1 -> label(countries.first())
            else -> countries.sorted().joinToString("、") { label(it) }
        }
}
