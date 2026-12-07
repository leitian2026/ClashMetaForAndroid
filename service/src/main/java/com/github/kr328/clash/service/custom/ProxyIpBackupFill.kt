package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpSourceRule

/**
 * CUSTOM #180: a selected country that has no IP at all after the source was read takes the IPs of a backup country
 * (rule.backupCountries, in order). The backup countries are only resolved when such an empty country exists, so a
 * run with every selected country filled costs nothing extra. An incomplete country (some domain unresolved) is not
 * empty: its pool may only be missing for now. The planner then treats the backup IPs as that country's pool, so
 * previous IPs still in it are kept and the country returns to its own IPs as soon as it has some again.
 */
internal object ProxyIpBackupFill {
    fun apply(
        rule: ProxyIpSourceRule,
        selected: Set<String>,
        first: CandidateData,
        collectBackups: (Set<String>) -> CandidateData,
    ): CandidateData {
        if (rule.backupCountries.isEmpty()) return first
        val empty = ProxyIpBackup.empty(selected, first.ips, first.incompleteCountries)
        if (empty.isEmpty()) return first
        val backups = ProxyIpBackup.usable(rule.backupCountries, selected)
        if (backups.isEmpty()) return first
        val more = collectBackups(backups.toSet())
        val fill = ProxyIpBackup.fill(empty, backups, more.ips, first.ips)
        // A configured backup the source has no node of (a subscription update dropped it), or one without any usable IP, is reported.
        val present = more.nodeCountries.values.toSet()
        val missing = backups.filter { it !in present }
        val noIp = backups.filter { it in present && more.ips[it].isNullOrEmpty() && it !in more.incompleteCountries }
        return first.copy(
            ips = fill.ips,
            sourcePorts = first.sourcePorts + more.sourcePorts,
            skippedDomains = first.skippedDomains + more.skippedDomains, // a skipped backup domain is retried like any other
            failedDomains = first.failedDomains + more.failedDomains,
            backupUsed = fill.used,
            backupMissing = missing,
            backupNoIp = noIp,
        )
    }
}
