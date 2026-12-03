package com.github.kr328.clash.service.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import org.json.JSONObject

/** #180: process-wide caches of the country IP feature; both caches are thread-safe on their own (@Synchronized). */
internal object ProxyIpSourceCaches {
    val resolve = ProxyIpResolveCache()
    val scans = ProxyIpScanCache()

    /** #180: an event dropped the resolved IPs of a source (manual preview / apply); the saved copy follows. */
    fun clearSource(sourceKey: String) {
        if (resolve.clear(sourceKey)) ProxyIpResolvePersist.saveIfChanged()
    }
}

/** #180: resolves source domains through the core, reusing cached results (policy B) and asking only for the rest. */
internal object ProxyIpDomainResolver {
    /** Serialises the core queries of this feature now that they can run outside the apply lock (never taken before it). */
    private val resolveLock = Any()

    private class Lookup(
        val resolved: LinkedHashMap<String, List<String>>,
        val failed: Set<String>, // #180: failed recently, not asked again until the failure memory expires
        val missing: List<String>,
    )

    private fun lookup(domains: Set<String>, stamp: ProxyIpResolveCache.Stamp?): Lookup {
        val cached = stamp?.let { ProxyIpSourceCaches.resolve.lookup(it, domains) }.orEmpty()
        val rest = domains.filter { it !in cached }
        val failed = stamp?.let { ProxyIpSourceCaches.resolve.lookupFailed(it, rest) }.orEmpty()
        return Lookup(LinkedHashMap(cached), failed, rest.filter { it !in failed })
    }

    private fun answered(found: Lookup): DomainResolution =
        DomainResolution(found.resolved, 0, found.failed.size, found.failed)

    fun resolve(domains: Set<String>, stamp: ProxyIpResolveCache.Stamp?): DomainResolution {
        if (domains.isEmpty()) return DomainResolution.EMPTY
        val first = lookup(domains, stamp)
        if (first.missing.isEmpty()) return answered(first)
        if (!CoreLoadedState.isLoaded || !ProxyIpNetworkState.online) { // #180: no network: no query, no wait; the run is marked for a rerun when the network is back
            return DomainResolution(first.resolved, first.missing.size, first.failed.size, first.missing.toSet() + first.failed)
        }
        return synchronized(resolveLock) {
            // A thread ahead of us in the queue may have just filled the cache: look again before asking the core.
            val found = lookup(domains, stamp)
            if (found.missing.isEmpty()) answered(found) else query(found, stamp)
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
            stamp?.let { ProxyIpSourceCaches.resolve.storeFailed(it, missing, escalate = false) } // #180: a weak network is not asked again at every event; a failed query does not lengthen the wait
            return DomainResolution(resolved, 0, missing.size + found.failed.size, missing.toSet() + found.failed, queryFailed = true)
        }
        stamp?.let { ProxyIpSourceCaches.resolve.store(it, fresh) }
        ProxyIpResolvePersist.saveIfChanged() // #180: only when something was stored
        resolved.putAll(fresh)
        val unresolved = missing.filter { resolved[it].isNullOrEmpty() }
        stamp?.let { ProxyIpSourceCaches.resolve.storeFailed(it, unresolved) } // #180: a domain without IPv4 waits longer each time
        return DomainResolution(resolved, 0, unresolved.size + found.failed.size, unresolved.toSet() + found.failed)
    }
}
