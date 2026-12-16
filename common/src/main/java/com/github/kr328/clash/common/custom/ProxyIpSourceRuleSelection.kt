package com.github.kr328.clash.common.custom

/** The newest saved target rule for a subscription controls its automatic application. */
object ProxyIpSourceRuleSelection {
    data class SavedRule(val rule: ProxyIpSourceRule, val modifiedAt: Long)

    fun latestForSource(rules: List<SavedRule>, sourceUuid: String): ProxyIpSourceRule? {
        val matching = rules.filter { it.rule.sourceUuid == sourceUuid }
        // Once a user explicitly saves a target, ignore legacy rules without this timestamp;
        // their file mtime may change later when history or application state is recorded.
        val explicitlySaved = matching.filter { it.rule.targetSelectedAt > 0L }
        val candidates = explicitlySaved.ifEmpty { matching }
        return candidates.maxWithOrNull(
            compareBy<SavedRule> { it.rule.targetSelectedAt.takeIf { at -> at > 0L } ?: it.modifiedAt }
                .thenBy { it.rule.targetUuid },
        )?.rule
    }

    fun latestBySource(rules: List<SavedRule>): Map<String, ProxyIpSourceRule> =
        rules.groupBy { it.rule.sourceUuid }.mapNotNull { (sourceUuid, candidates) ->
            latestForSource(candidates, sourceUuid)?.let { sourceUuid to it }
        }.toMap()

    fun hasSelectedCountries(rule: ProxyIpSourceRule): Boolean =
        if (rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget) {
            rule.nodeCountries[rule.hostsDomain].orEmpty().isNotEmpty()
        } else {
            rule.selectedCountries.isNotEmpty()
        }
}
