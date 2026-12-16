package com.github.kr328.clash.common.custom

/** Persisted configuration for applying country-matched subscription IPs to one local profile. */
data class ProxyIpSourceRule(
    val sourceUuid: String,
    val targetUuid: String,
    val mode: Mode,
    val selectedCountries: List<String> = emptyList(),
    /** Country overrides keyed by target node; missing keys inherit the rule selection. */
    val nodeCountries: Map<String, Set<String>> = emptyMap(),
    val countPerCountry: Int = 1,
    val hostsDomain: String = "",
    /** Automatically follow the currently selected proxy node server domain. */
    val hostsAutoTarget: Boolean = false,
    val hostsOriginalEntry: String = "",
    /** Apply source ports together with hosts IPs; disabled by default. */
    val applyPort: Boolean = false,
    val serverNodeNames: List<String> = emptyList(),
    /** Explicit country overrides keyed by target node name. */
    val serverNodeCountries: Map<String, String> = emptyMap(),
    /** Last applied IPs, keyed by country in hosts mode and by target node name in server mode. */
    val lastWrittenIps: Map<String, List<String>> = emptyMap(),
    /** Original server values captured before the first managed replacement. */
    val originalServers: Map<String, String> = emptyMap(),
    /** Last observed node-name to ISO country-code mapping. */
    val lastNodeCountries: Map<String, String> = emptyMap(),
    val pendingRerun: String = "",
    val lastAppliedAt: Long = 0L,
    val lastResult: String = "",
    /** Automatic mode: only a selection made in this proxy group is followed; empty follows every group. */
    val followGroup: String = "",
    /** Successful writes, newest first (see [ProxyIpHistory]); kept by the writer, a page's copy may be older. */
    val history: List<ProxyIpHistoryEntry> = emptyList(),
    /** #180: before an IP is written, check through the node that it works; off by default (only the IPs about to be written are tested). */
    val reachCheck: Boolean = false,
    /** #180: the port an automatic run wants to move to, and since when; it moves there once the wish has lasted long enough (see ProxyIpPortPlan.settlePort). Kept by the writer. */
    val pendingPort: String = "",
    val pendingPortSince: Long = 0L,
    /** #180: up to [ProxyIpBackup.MAX] backup countries, in order: a selected country with no IP at all takes the IPs of the first usable one. */
    val backupCountries: List<String> = emptyList(),
    /** #180: which backup currently stands in for which selected country (country -> backup); kept by the writer. */
    val lastBackups: Map<String, String> = emptyMap(),
    /** #180: server mode: which written target node stands on which backup country (node -> backup); kept by the writer. */
    val lastBackupNodes: Map<String, String> = emptyMap(),
    /** Timestamp of the user's last explicit target save; rule/history writes must not change it. */
    val targetSelectedAt: Long = 0L,
) {
    enum class Mode { Hosts, Server }

    fun normalized(): ProxyIpSourceRule = copy(countPerCountry = countPerCountry.coerceAtLeast(1))
}
