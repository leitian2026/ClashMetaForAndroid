package com.github.kr328.clash.service.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import org.json.JSONObject

/** #180: process-wide caches of the country IP feature; all users hold [ProxyIpSourceApplier.applyLock]. */
internal object ProxyIpSourceCaches {
    val resolve = ProxyIpResolveCache()
    val scans = ProxyIpScanCache()
}

internal data class DomainResolution(
    val resolved: Map<String, List<String>>,
    /** Domains not asked because the core has not loaded a config yet. */
    val skipped: Int,
    /** Domains asked but not resolved to a usable IPv4 (or the whole query failed). */
    val failed: Int,
    /** Domains (lower case, no trailing dot) without a usable result: their countries have an incomplete pool. */
    val unresolved: Set<String>,
) {
    companion object {
        val EMPTY = DomainResolution(emptyMap(), 0, 0, emptySet())
    }
}

/** #180: resolves source domains through the core, reusing cached results (policy B) and asking only for the rest. */
internal object ProxyIpDomainResolver {
    fun resolve(domains: Set<String>, stamp: ProxyIpResolveCache.Stamp?): DomainResolution {
        if (domains.isEmpty()) return DomainResolution.EMPTY
        val cached = stamp?.let { ProxyIpSourceCaches.resolve.lookup(it, domains) }.orEmpty()
        val resolved = LinkedHashMap(cached)
        val missing = domains.filter { it !in cached }
        if (missing.isEmpty()) return DomainResolution(resolved, 0, 0, emptySet())
        if (!CoreLoadedState.isLoaded) return DomainResolution(resolved, missing.size, 0, missing.toSet())
        val fresh = LinkedHashMap<String, List<String>>()
        try {
            val request = JSONObject()
                .put("kind", "ip")
                .put("mode", "resolve")
                .put("domains", missing.joinToString(" "))
                .toString()
            // A stuck core query must not hold applyLock forever; a timeout takes the "domains unresolved" path below.
            val answer = ProxyIpResolveGuard.runWithTimeout(
                ProxyIpResolveGuard.TIMEOUT_MS,
                { CustomConnections.close(CustomConnections.CANCEL_CHECK) },
            ) { CustomConnections.query(CustomConnections.SORT_CHECK, request) } ?: error("resolve timeout")
            IpTestReport.parse(answer).resolved.forEach { item ->
                fresh[item.domain.lowercase().trimEnd('.')] = item.ips.filter(ProxyIpSourceApplier::isPublicIpv4)
            }
        } catch (_: Exception) {
            return DomainResolution(resolved, 0, missing.size, missing.toSet())
        }
        stamp?.let { ProxyIpSourceCaches.resolve.store(it, fresh) }
        resolved.putAll(fresh)
        val unresolved = missing.filter { resolved[it].isNullOrEmpty() }.toSet()
        return DomainResolution(resolved, 0, unresolved.size, unresolved)
    }
}
