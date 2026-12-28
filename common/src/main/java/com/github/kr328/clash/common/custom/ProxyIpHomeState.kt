package com.github.kr328.clash.common.custom

import java.util.TimeZone

/**
 * CUSTOM #180: everything the home page's "国家 IP 更新" card shows, for the rule [ProxyIpSourceStore.forHome] picked. Built when the
 * rule file changed; [withTime] only redoes the "how long ago" text (once a minute, no file read).
 */
data class ProxyIpHomeState(
    val targetUuid: String,
    val result: String,
    val failed: Boolean,
    val changes: List<ProxyIpKeyCount>, // of the newest write in the history, empty when there is none
    val trigger: String,
    val appliedAt: Long,
    val time: String,
    val writtenIps: Set<String>, // every IP of the last write; the proxy card marks the ones it uses
    val backups: String = "", // CUSTOM #180: "备用中：US 美国 → JP 日本" while a backup country is in use, else empty
) {
    fun withTime(now: Long, zone: TimeZone = TimeZone.getDefault()): ProxyIpHomeState = copy(time = ProxyIpResultText.writeTime(appliedAt, now, zone))

    /** CUSTOM #180: what the card's "clear" button remembers: it changes with a new result or a new write, not with the time. */
    val clearKey: String get() = listOf(targetUuid, result, trigger, appliedAt, changes).joinToString("\n")

    val clearable: Boolean get() = result.isNotBlank() || changes.isNotEmpty()

    /** Without the result and change lines while [key] is what was cleared; the backup line and write time stay. */
    fun cleared(key: String?): ProxyIpHomeState =
        if (key == clearKey) copy(result = "", failed = false, changes = emptyList(), trigger = "") else this

    companion object {
        /** [compact]: the home card's short result ([ProxyIpResultText.compact]); the rule page shows all of it. */
        fun of(rule: ProxyIpSourceRule, now: Long, zone: TimeZone = TimeZone.getDefault(), compact: Boolean = false): ProxyIpHomeState {
            val entry = rule.history.firstOrNull()
            val shown = ProxyIpResultText.shown(rule.lastResult)
            return ProxyIpHomeState(
                rule.targetUuid, if (compact) ProxyIpResultText.compact(shown) else shown, ProxyIpResultText.isFailure(rule.lastResult),
                ProxyIpHistoryView.keyCounts(entry), entry?.trigger.orEmpty(), rule.lastAppliedAt,
                ProxyIpResultText.writeTime(rule.lastAppliedAt, now, zone), rule.lastWrittenIps.values.flatten().toSet(),
                // CUSTOM #180: server mode names the target nodes (its written keys are node names), hosts mode the countries
                if (rule.mode == ProxyIpSourceRule.Mode.Server) ProxyIpBackup.nodeLine(rule.lastBackupNodes, ProxyIpCountryText::label)
                else ProxyIpBackup.line(rule.lastBackups, ProxyIpCountryText::label),
            )
        }
    }
}
