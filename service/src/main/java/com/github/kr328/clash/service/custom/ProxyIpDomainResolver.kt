package com.github.kr328.clash.service.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import org.json.JSONObject

/** #180: process-wide caches of the country IP feature; both caches are thread-safe on their own (@Synchronized). */
internal object ProxyIpSourceCaches {
    val resolve = ProxyIpResolveCache()
    val scans = ProxyIpScanCache()
}

/** #180: resolves source domains through the core, reusing cached results (policy B) and asking only for the rest. */
internal object ProxyIpDomainResolver {
    /** Serialises the core queries of this feature now that they can run outside the apply lock (never taken before it). */
    private val resolveLock = Any()

    private class Lookup(val resolved: LinkedHashMap<String, List<String>>, val missing: List<String>)

    private fun lookup(domains: Set<String>, stamp: ProxyIpResolveCache.Stamp?): Lookup {
        val cached = stamp?.let { ProxyIpSourceCaches.resolve.lookup(it, domains) }.orEmpty()
        return Lookup(LinkedHashMap(cached), domains.filter { it !in cached })
    }

    fun resolve(domains: Set<String>, stamp: ProxyIpResolveCache.Stamp?): DomainResolution {
        if (domains.isEmpty()) return DomainResolution.EMPTY
        val first = lookup(domains, stamp)
        if (first.missing.isEmpty()) return DomainResolution(first.resolved, 0, 0, emptySet())
        if (!CoreLoadedState.isLoaded) return DomainResolution(first.resolved, first.missing.size, 0, first.missing.toSet())
        return synchronized(resolveLock) {
            // A thread ahead of us in the queue may have just filled the cache: look again before asking the core.
            val found = lookup(domains, stamp)
            if (found.missing.isEmpty()) DomainResolution(found.resolved, 0, 0, emptySet()) else query(found, stamp)
        }
    }

    private fun query(found: Lookup, stamp: ProxyIpResolveCache.Stamp?): DomainResolution {
        val resolved = found.resolved
        val missing = found.missing
        val fresh = LinkedHashMap<String, List<String>>()
        try {
            val request = JSONObject()
                .put("kind", "ip")
                .put("mode", "resolve")
                .put("domains", missing.joinToString(" "))
                .toString()
            // A stuck core query must not block the resolve queue forever; a timeout takes the "domains unresolved" path below.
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
