package com.github.kr328.clash.service.custom

/**
 * #180: in-memory cache of resolved domain IPs (policy B). Resolved IPs are dropped only by events:
 * a subscription update replaces the source file (stamp changes), or a manual preview / apply calls [clear].
 * Failed or empty results are never stored as IPs; a domain that failed is only remembered as failed for
 * [failureTtlMs] (same events clear it), so a dead domain or a weak network is not asked again at every event.
 * Nothing is persisted; a process restart starts empty. No Android dependency.
 */
class ProxyIpResolveCache(
    private val maxDomainsPerSource: Int = 512,
    private val failureTtlMs: Long = FAILURE_TTL_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    companion object {
        /** How long a failed domain is not asked again. */
        const val FAILURE_TTL_MS = 5 * 60_000L
    }

    data class Stamp(val sourceKey: String, val modified: Long, val length: Long)

    private class Entry(val modified: Long, val length: Long) {
        val ips = HashMap<String, List<String>>()
        val failedUntil = HashMap<String, Long>()
    }

    private val entries = HashMap<String, Entry>()

    /** The entry of this source stamp; an entry made for another stamp is dropped. */
    private fun valid(stamp: Stamp): Entry? {
        val entry = entries[stamp.sourceKey] ?: return null
        if (entry.modified != stamp.modified || entry.length != stamp.length) {
            entries.remove(stamp.sourceKey)
            return null
        }
        return entry
    }

    /** Cached IPs of the wanted [domains] (lower case, no trailing dot); an entry made for another source stamp is dropped. */
    @Synchronized
    fun lookup(stamp: Stamp, domains: Collection<String>): Map<String, List<String>> {
        val entry = valid(stamp) ?: return emptyMap()
        val hit = LinkedHashMap<String, List<String>>()
        domains.forEach { domain -> entry.ips[domain]?.let { hit[domain] = it } }
        return hit
    }

    /** The wanted [domains] that failed less than [failureTtlMs] ago and have no cached IPs. */
    @Synchronized
    fun lookupFailed(stamp: Stamp, domains: Collection<String>): Set<String> {
        val entry = valid(stamp) ?: return emptySet()
        if (entry.failedUntil.isEmpty()) return emptySet()
        val now = clock()
        entry.failedUntil.values.removeAll { it <= now }
        val failed = LinkedHashSet<String>()
        domains.forEach { domain -> if (domain in entry.failedUntil && domain !in entry.ips) failed.add(domain) }
        return failed
    }

    /** Stores only non-empty results; a stored domain is no longer remembered as failed. */
    @Synchronized
    fun store(stamp: Stamp, resolved: Map<String, List<String>>) {
        val usable = resolved.filterValues { it.isNotEmpty() }
        if (usable.isEmpty()) return
        val entry = valid(stamp) ?: Entry(stamp.modified, stamp.length).also { entries[stamp.sourceKey] = it }
        usable.forEach { (domain, ips) ->
            if (entry.ips.size < maxDomainsPerSource || domain in entry.ips) {
                entry.ips[domain] = ips
                entry.failedUntil.remove(domain)
            }
        }
    }

    /** Remembers [domains] as failed from now on for [failureTtlMs]. */
    @Synchronized
    fun storeFailed(stamp: Stamp, domains: Collection<String>) {
        if (domains.isEmpty()) return
        val entry = valid(stamp) ?: Entry(stamp.modified, stamp.length).also { entries[stamp.sourceKey] = it }
        val until = clock() + failureTtlMs
        domains.forEach { domain ->
            if (domain !in entry.ips && (entry.failedUntil.size < maxDomainsPerSource || domain in entry.failedUntil)) {
                entry.failedUntil[domain] = until
            }
        }
    }

    @Synchronized
    fun clear(sourceKey: String) {
        entries.remove(sourceKey)
    }

    @Synchronized
    fun clearAll() {
        entries.clear()
    }
}
