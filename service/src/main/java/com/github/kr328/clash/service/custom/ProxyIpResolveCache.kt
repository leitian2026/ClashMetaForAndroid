package com.github.kr328.clash.service.custom

/**
 * #180: in-memory cache of resolved domain IPs (policy B). Entries are dropped only by events:
 * a subscription update replaces the source file (stamp changes), or a manual preview / apply calls [clear].
 * Failed or empty results are never stored. Nothing is persisted; a process restart starts empty. No Android dependency.
 */
class ProxyIpResolveCache(private val maxDomainsPerSource: Int = 512) {
    data class Stamp(val sourceKey: String, val modified: Long, val length: Long)

    private class Entry(val modified: Long, val length: Long) {
        val ips = HashMap<String, List<String>>()
    }

    private val entries = HashMap<String, Entry>()

    /** Cached IPs of the wanted [domains] (lower case, no trailing dot); an entry made for another source stamp is dropped. */
    @Synchronized
    fun lookup(stamp: Stamp, domains: Collection<String>): Map<String, List<String>> {
        val entry = entries[stamp.sourceKey] ?: return emptyMap()
        if (entry.modified != stamp.modified || entry.length != stamp.length) {
            entries.remove(stamp.sourceKey)
            return emptyMap()
        }
        val hit = LinkedHashMap<String, List<String>>()
        domains.forEach { domain -> entry.ips[domain]?.let { hit[domain] = it } }
        return hit
    }

    /** Stores only non-empty results. */
    @Synchronized
    fun store(stamp: Stamp, resolved: Map<String, List<String>>) {
        val usable = resolved.filterValues { it.isNotEmpty() }
        if (usable.isEmpty()) return
        var entry = entries[stamp.sourceKey]
        if (entry == null || entry.modified != stamp.modified || entry.length != stamp.length) {
            entry = Entry(stamp.modified, stamp.length)
            entries[stamp.sourceKey] = entry
        }
        usable.forEach { (domain, ips) ->
            if (entry.ips.size < maxDomainsPerSource || domain in entry.ips) entry.ips[domain] = ips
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
