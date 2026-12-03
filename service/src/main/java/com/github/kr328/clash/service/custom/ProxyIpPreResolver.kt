package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.service.util.importedDir

/**
 * #180: asks the core to resolve a rule's source domains before the apply lock is taken (a slow resolve used to hold
 * the lock for up to 30 seconds and queue every node-switch follow, preview and apply behind it). Best effort: any
 * problem returns nothing and the locked step resolves by itself exactly as before.
 */
internal object ProxyIpPreResolver {
    fun forRule(context: Context, rule: ProxyIpSourceRule, manual: Boolean = false): ProxyIpPreResolved {
        val resolved = resolveDomains(context, rule, manual)
        // CUSTOM #180: the rule's switch: the IPs about to be written are tested through the node, still before the lock
        return if (rule.reachCheck) resolved + ProxyIpReachCheck.forRule(context, rule, manual, resolved) else resolved
    }

    private fun resolveDomains(context: Context, rule: ProxyIpSourceRule, manual: Boolean): ProxyIpPreResolved {
        if (!CoreLoadedState.isLoaded || !ProxyIpNetworkState.online) return ProxyIpPreResolved.NONE // nothing would be asked; the locked step reports it
        ProxyIpResolvePersist.attach(context)
        return try {
            resolve(context, rule, manual)
        } catch (_: Exception) {
            ProxyIpPreResolved.NONE
        }
    }

    private fun resolve(context: Context, rule: ProxyIpSourceRule, manual: Boolean): ProxyIpPreResolved {
        val sourceFile = context.importedDir.resolve(rule.sourceUuid + "/config.yaml")
        if (!sourceFile.isFile || sourceFile.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return ProxyIpPreResolved.NONE
        val indexed = ProxyIpSourceCaches.scans.get(sourceFile, ::readText) ?: return ProxyIpPreResolved.NONE
        val automaticHosts = rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget
        if (automaticHosts) {
            // Same order as the planner: a target that cannot be found never costs a core query.
            val targetFile = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
            if (!targetFile.isFile || targetFile.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return ProxyIpPreResolved.NONE
            val targetScan = ProxyIpSourceCaches.scans.get(targetFile, ::readText)?.scan ?: return ProxyIpPreResolved.NONE
            val server = ProxyIpSourceAutoTarget.resolve(rule.hostsDomain, targetScan) ?: return ProxyIpPreResolved.NONE
            if (ProxyIpSourceAutoTarget.isIpLiteral(server)) return ProxyIpPreResolved.NONE // #180: the run is skipped, nothing to resolve
        }
        val countries = if (automaticHosts) ProxyIpNodeCountries.countriesFor(rule, rule.hostsDomain) else rule.selectedCountries.toSet()
        val stamp = ProxyIpResolveCache.Stamp(rule.sourceUuid, sourceFile.lastModified(), sourceFile.length())
        val domains = ProxyIpSourceDomains.of(indexed.scan, countries, indexed.matches)
        if (domains.isEmpty()) return ProxyIpPreResolved.NONE
        if (ProxyIpStagedResolve.eligible(rule, manual)) {
            // #180: staged: resolve only what the chosen IPs need; the cache is filled and the locked step reads it.
            val needs = ProxyIpSourceDomains.needs(
                indexed.scan, countries, indexed.matches, rule.lastWrittenIps, rule.countPerCountry, ProxyIpSourceApplier::isPublicIpv4,
            )
            ProxyIpStagedResolve.run(needs) { ProxyIpDomainResolver.resolve(it, stamp) }
            return ProxyIpPreResolved.NONE
        }
        val resolution = ProxyIpDomainResolver.resolve(domains, stamp)
        return ProxyIpPreResolved(listOf(ProxyIpPreResolved.Item(rule.targetUuid, stamp, domains, resolution)))
    }

    private fun readText(file: java.io.File): String? = try {
        file.readText(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
