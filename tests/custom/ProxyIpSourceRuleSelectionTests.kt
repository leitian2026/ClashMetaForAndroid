package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceRuleSelection

object ProxyIpSourceRuleSelectionTests { // CUSTOM #180
    fun run() {
        fun rule(source: String, target: String, countries: List<String> = emptyList()) =
            ProxyIpSourceRule(source, target, ProxyIpSourceRule.Mode.Hosts, nodeCountries = if (countries.isEmpty()) emptyMap() else mapOf("node-x" to countries.toSet()))

        val old = rule("source-a", "target-old", listOf("JP"))
        val current = rule("source-a", "target-new")
        val otherSource = rule("source-b", "target-other", listOf("US"))
        val selected = current.copy(targetSelectedAt = 200L)
        val saved = listOf(
            ProxyIpSourceRuleSelection.SavedRule(old, 5_000L),
            ProxyIpSourceRuleSelection.SavedRule(selected, 100L),
            ProxyIpSourceRuleSelection.SavedRule(otherSource, 300L),
        )

        check(
            ProxyIpSourceRuleSelection.latestForSource(saved, "source-a") == selected,
            "a later explicit target save wins even when an old rule file was modified more recently",
        )
        check(
            ProxyIpSourceRuleSelection.latestForSource(saved, "source-b") == otherSource,
            "another subscription keeps its own newest target",
        )
        val latestBySource = ProxyIpSourceRuleSelection.latestBySource(saved)
        check(
            latestBySource["source-a"] == selected && latestBySource["source-b"] == otherSource,
            "automatic rerun batches contain only the newest target for each subscription",
        )
        check(
            latestBySource["source-a"]?.targetUuid != old.targetUuid,
            "an older target with a newer history-file modification time is excluded from automatic reruns",
        )
        check(
            ProxyIpSourceRuleSelection.latestForSource(saved, "source-a", old.targetUuid) == old,
            "the rule of the profile in use runs even when another target was saved later",
        )
        check(
            ProxyIpSourceRuleSelection.latestBySource(saved, otherSource.targetUuid)["source-a"] == selected,
            "a profile in use without a rule for this subscription keeps the newest saved target",
        )
        check(
            ProxyIpSourceRuleSelection.latestForSource(saved, "missing") == null,
            "a subscription without a rule has no automatic target",
        )
        check(
            !ProxyIpSourceRuleSelection.hasSelectedCountries(current),
            "an empty current target rule disables automatic IP application",
        )
        check(
            ProxyIpSourceRuleSelection.hasSelectedCountries(old),
            "the retained old rule still contains its selected country",
        )
        val automatic = current.copy(
            hostsDomain = "node-a",
            selectedCountries = listOf("JP"),
            nodeCountries = mapOf("node-a" to emptySet(), "node-b" to setOf("US")),
        )
        check(
            ProxyIpSourceRuleSelection.hasSelectedCountries(automatic),
            "hosts mode: any node with countries lets the run start (the followed node is checked with the target config)",
        )
        check(
            !ProxyIpSourceRuleSelection.hasSelectedCountries(automatic.copy(nodeCountries = mapOf("node-a" to emptySet()))),
            "hosts mode: no node has a country, nothing runs; the rule's selectedCountries are not used",
        )
        check(
            ProxyIpSourceRuleSelection.hasSelectedCountries(automatic.copy(mode = ProxyIpSourceRule.Mode.Server, nodeCountries = emptyMap())),
            "server mode uses the rule's selected countries",
        )
        check(
            ProxyIpSourceRuleSelection.latestForSource(
                listOf(
                    ProxyIpSourceRuleSelection.SavedRule(old.copy(targetSelectedAt = 200L), 100L),
                    ProxyIpSourceRuleSelection.SavedRule(selected.copy(targetSelectedAt = 200L), 100L),
                ),
                "source-a",
            )?.targetUuid == "target-old",
            "equal explicit timestamps use the target UUID as a deterministic tie-breaker",
        )
    }
}
