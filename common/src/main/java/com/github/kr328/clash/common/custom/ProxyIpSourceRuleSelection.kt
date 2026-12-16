package com.github.kr328.clash.common.custom

/** CUSTOM #180: the newest saved target rule for a subscription controls its automatic application. */
object ProxyIpSourceRuleSelection {
    data class SavedRule(val rule: ProxyIpSourceRule, val modifiedAt: Long)

    fun latestForSource(rules: List<SavedRule>, sourceUuid: String): ProxyIpSourceRule? =
        rules.asSequence()
            .filter { it.rule.sourceUuid == sourceUuid }
            .maxByOrNull { it.modifiedAt }
            ?.rule

    fun hasSelectedCountries(rule: ProxyIpSourceRule): Boolean =
        if (rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget) {
            rule.nodeCountries[rule.hostsDomain].orEmpty().isNotEmpty()
        } else {
            rule.selectedCountries.isNotEmpty()
        }
}
