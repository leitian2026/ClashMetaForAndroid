package com.github.kr328.clash.service.custom

/**
 * #180: the short memory of IPs that failed the reachability check through a node. Every event runs the check again, and
 * a dead IP costs up to six seconds, so for [TTL_MS] the same node, IP and port are not asked again. Only failures are
 * remembered (a working IP is always asked again); the memory lives in RAM, is cleared when the network changes and on
 * every manual run, and holds at most [MAX_ENTRIES] entries. No Android dependency.
 */
internal class ProxyIpReachMemory(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }, // monotonic: a changed wall clock changes nothing
    private val ttlMs: Long = TTL_MS,
) {
    private val failed = LinkedHashMap<String, Long>()

    @Synchronized
    fun isFailed(key: String): Boolean {
        val at = failed[key] ?: return false
        if (clock() - at >= ttlMs) {
            failed.remove(key)
            return false
        }
        return true
    }

    @Synchronized
    fun markFailed(key: String) {
        failed.remove(key) // a renewed entry becomes the newest one
        if (failed.size >= MAX_ENTRIES) failed.remove(failed.keys.first())
        failed[key] = clock()
    }

    @Synchronized
    fun clear() {
        failed.clear()
    }

    companion object {
        const val TTL_MS = 5 * 60 * 1000L
        const val MAX_ENTRIES = 200

        /** What a failure depends on: the node it was tried through, the IP, and the port that would be written ("" = the node's own). */
        fun key(node: String, ip: String, port: String): String = "$node|$ip|$port"
    }
}
