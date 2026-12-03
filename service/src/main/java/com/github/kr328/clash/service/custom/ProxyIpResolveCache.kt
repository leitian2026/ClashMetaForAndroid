package com.github.kr328.clash.service.custom

/**
 * #180: in-memory cache of resolved domain IPs (policy B). Resolved IPs are dropped by events: a subscription update
 * that changes the node list replaces the source file (stamp changes), or a manual preview / apply calls [clear].
 * A subscription update that leaves the node list unchanged keeps the entry for at most [UPDATE_KEEP_MS] (see [onSourceUpdated]).
 * Failed or empty results are never stored as IPs; a domain that failed is only remembered as failed for a while
 * (5 minutes, then 15, then 60 minutes while it keeps failing; [clear], [clearFailures] and a success reset it), so a dead
 * domain or a weak network is not asked again at every event.
 * The IPs can be saved and restored across process restarts ([exportSaved] / [importSaved], 12 hours at most); failures never are.
 * No Android dependency.
 */
class ProxyIpResolveCache(
    private val maxDomainsPerSource: Int = 512,
    private val failureTtlMs: Long = FAILURE_TTL_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val wallClock: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        /** How long a domain is not asked again after its first failure; later failures wait [FAILURE_STEPS] times this. */
        const val FAILURE_TTL_MS = 5 * 60_000L

        /** Multipliers of the failure wait by number of failures in a row: 5, 15, then 60 minutes. */
        private val FAILURE_STEPS = longArrayOf(1L, 3L, 12L)

        /** Resolved IPs older than this are not kept over a subscription update with an unchanged node list, nor restored after a restart. */
        const val UPDATE_KEEP_MS = 12 * 60 * 60_000L
    }

    data class Stamp(val sourceKey: String, val modified: Long, val length: Long)

    /** One source's resolved IPs as saved to disk. */
    class Saved(
        val sourceKey: String,
        val modified: Long,
        val length: Long,
        val fingerprint: String,
        val createdAt: Long,
        val ips: Map<String, List<String>>,
    )

    private class Entry(var modified: Long, var length: Long, var fingerprint: String, val createdAt: Long) {
        val ips = HashMap<String, List<String>>()
        val failedUntil = HashMap<String, Long>()
        val failCount = HashMap<String, Int>()
    }

    private val entries = HashMap<String, Entry>()

    /** Counts changes of the IPs that would be saved, so the saver writes only when something changed. */
    @get:Synchronized
    var changes = 0L
        private set

    /** The entry of this source stamp; an entry made for another stamp is dropped. */
    private fun valid(stamp: Stamp): Entry? {
        val entry = entries[stamp.sourceKey] ?: return null
        if (entry.modified != stamp.modified || entry.length != stamp.length) {
            entries.remove(stamp.sourceKey)
            changes++
            return null
        }
        return entry
    }

    private fun create(stamp: Stamp): Entry =
        Entry(stamp.modified, stamp.length, "", wallClock()).also { entries[stamp.sourceKey] = it; changes++ }

    /** Cached IPs of the wanted [domains] (lower case, no trailing dot); an entry made for another source stamp is dropped. */
    @Synchronized
    fun lookup(stamp: Stamp, domains: Collection<String>): Map<String, List<String>> {
        val entry = valid(stamp) ?: return emptyMap()
        val hit = LinkedHashMap<String, List<String>>()
        domains.forEach { domain -> entry.ips[domain]?.let { hit[domain] = it } }
        return hit
    }

    /** The wanted [domains] that failed less than their failure wait ago and have no cached IPs. */
    @Synchronized
    fun lookupFailed(stamp: Stamp, domains: Collection<String>): Set<String> {
        val entry = valid(stamp) ?: return emptySet()
        if (entry.failedUntil.isEmpty()) return emptySet()
        val now = clock()
        entry.failedUntil.values.removeAll { it <= now } // the failure count stays: the next wait is longer
        val failed = LinkedHashSet<String>()
        domains.forEach { domain -> if (domain in entry.failedUntil && domain !in entry.ips) failed.add(domain) }
        return failed
    }

    /** Stores only non-empty results; a stored domain is no longer remembered as failed. */
    @Synchronized
    fun store(stamp: Stamp, resolved: Map<String, List<String>>) {
        val usable = resolved.filterValues { it.isNotEmpty() }
        if (usable.isEmpty()) return
        val entry = valid(stamp) ?: create(stamp)
        usable.forEach { (domain, ips) ->
            if (entry.ips.size < maxDomainsPerSource || domain in entry.ips) {
                if (entry.ips[domain] != ips) changes++
                entry.ips[domain] = ips
                entry.failedUntil.remove(domain)
                entry.failCount.remove(domain)
            }
        }
    }

    /**
     * Remembers [domains] as failed from now on. A domain that keeps failing waits longer each time (see [FAILURE_STEPS]);
     * with [escalate] false (the whole query failed, which says little about the domain) the wait stays at the first step
     * and the count does not grow.
     */
    @Synchronized
    fun storeFailed(stamp: Stamp, domains: Collection<String>, escalate: Boolean = true) {
        if (domains.isEmpty()) return
        val entry = valid(stamp) ?: create(stamp)
        val now = clock()
        domains.forEach { domain ->
            if (domain !in entry.ips && (entry.failedUntil.size < maxDomainsPerSource || domain in entry.failedUntil)) {
                val count = if (escalate) (entry.failCount[domain] ?: 0) + 1 else 1
                if (escalate && (entry.failCount.size < maxDomainsPerSource || domain in entry.failCount)) entry.failCount[domain] = count
                val step = FAILURE_STEPS[(count - 1).coerceIn(0, FAILURE_STEPS.size - 1)]
                entry.failedUntil[domain] = now + failureTtlMs * step
            }
        }
    }

    /** Forgets every failure of every source (the network changed: what failed before may resolve now). */
    @Synchronized
    fun clearFailures() {
        entries.values.forEach {
            it.failedUntil.clear()
            it.failCount.clear()
        }
    }

    /** True when the source had an entry. */
    @Synchronized
    fun clear(sourceKey: String): Boolean {
        val removed = entries.remove(sourceKey) != null
        if (removed) changes++
        return removed
    }

    @Synchronized
    fun clearAll() {
        if (entries.isNotEmpty()) changes++
        entries.clear()
    }

    /**
     * A subscription update replaced the source file ([stamp] is the new file's) whose node list has [fingerprint].
     * The entry is kept (moved to the new stamp) when it was made for the same node list less than [UPDATE_KEEP_MS] ago;
     * otherwise it is dropped. Either way an entry for the new stamp exists afterwards. Returns true when it was kept.
     */
    @Synchronized
    fun onSourceUpdated(stamp: Stamp, fingerprint: String): Boolean {
        val entry = entries[stamp.sourceKey]
        val keep = entry != null && fingerprint.isNotEmpty() && entry.fingerprint == fingerprint &&
            wallClock() - entry.createdAt in 0 until UPDATE_KEEP_MS
        if (keep && entry != null) {
            entry.modified = stamp.modified
            entry.length = stamp.length
        } else {
            create(stamp).fingerprint = fingerprint
        }
        changes++
        return keep
    }

    /** The IPs of every source, for saving; failures are not included. */
    @Synchronized
    fun exportSaved(): List<Saved> = entries.map { (key, entry) ->
        Saved(key, entry.modified, entry.length, entry.fingerprint, entry.createdAt, HashMap(entry.ips))
    }

    /** Restores saved sources that are younger than [UPDATE_KEEP_MS]; existing entries are left alone. */
    @Synchronized
    fun importSaved(saved: List<Saved>) {
        val now = wallClock()
        saved.forEach { item ->
            if (item.sourceKey in entries || now - item.createdAt !in 0 until UPDATE_KEEP_MS) return@forEach
            val entry = Entry(item.modified, item.length, item.fingerprint, item.createdAt)
            item.ips.forEach { (domain, ips) ->
                if (ips.isNotEmpty() && entry.ips.size < maxDomainsPerSource) entry.ips[domain] = ips
            }
            entries[item.sourceKey] = entry
        }
    }
}
