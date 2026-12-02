package com.github.kr328.clash.common.custom

/** Stable, subscription-order-preserving IP selection for country-based proxy updates. */
object ProxyIpSelection {
    data class CountrySelection(
        val selected: List<String>,
        val shortage: Int,
        val hasCandidates: Boolean,
    )

    /**
     * Scheme 12: retain previous IPs and fill remaining slots in subscription order.
     * Previous IPs still in the pool are never swapped out; only vanished ones are replaced.
     */
    fun selectCountry(
        previous: List<String>,
        candidates: List<String>,
        count: Int,
        keepPrevious: Boolean = false,
    ): CountrySelection {
        val available = candidates.distinct()
        if (available.isEmpty()) return CountrySelection(emptyList(), 0, false)
        val limit = count.coerceAtLeast(1)
        if (keepPrevious) {
            val selected = previous.distinct().filter { it in available }.take(limit).toMutableList()
            fillDiverse(selected, available, limit)
            return CountrySelection(selected, (limit - selected.size).coerceAtLeast(0), true)
        }
        if (available.size <= limit) return CountrySelection(available, (limit - available.size).coerceAtLeast(0), true)
        val previousLast = previous.lastOrNull()?.let(available::indexOf)?.takeIf { it >= 0 }
        val start = previousLast?.let { (it + 1) % available.size } ?: 0
        val selected = List(limit) { offset -> available[(start + offset) % available.size] }
        return CountrySelection(selected, 0, true)
    }

    /** #180: the /24 of an IPv4 address (a value without a dot is its own group). */
    private fun group(ip: String): String = ip.substringBeforeLast('.')

    /** #180: fills free slots in order, first with IPs from /24 groups not yet used, then with whatever is left. */
    private fun fillDiverse(selected: MutableList<String>, order: List<String>, limit: Int) {
        if (selected.size >= limit) return
        val used = HashSet<String>()
        selected.forEach { used.add(group(it)) }
        order.forEach { ip -> if (selected.size < limit && ip !in selected && used.add(group(ip))) selected += ip }
        order.forEach { ip -> if (selected.size < limit && ip !in selected) selected += ip }
    }

    /** #180: IPv4 strings in numeric order (anything else sorts after, as text), so the same answer always gives the same order. */
    fun sortedIpv4(ips: List<String>): List<String> {
        fun key(ip: String): Long? {
            val parts = ip.split('.')
            if (parts.size != 4) return null
            var value = 0L
            for (part in parts) value = value * 256 + (part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null)
            return value
        }
        return ips.sortedWith(compareBy<String> { key(it) == null }.thenBy { key(it) ?: 0L }.thenBy { it })
    }

    /**
     * Assigns one current subscription IP per target node. Existing assignments are kept
     * when still available; remaining nodes are filled in target order and subscription order.
     * A null result means there was no unused candidate and the caller must keep that node's
     * original server value.
     *
     * [rotate] is the manual "next batch": when the pool is larger than the node count, every node gets a new IP,
     * taken in subscription order from the position after the last IP in use (wrapping around). With no spare
     * candidate there is nothing to rotate and the stable assignment above applies.
     */
    fun selectServerAssignments(
        previous: List<String?>,
        candidates: List<String>,
        rotate: Boolean = false,
    ): List<String?> {
        val available = candidates.distinct()
        if (rotate && previous.isNotEmpty() && available.size > previous.size) {
            val lastUsed = previous.lastOrNull { it != null && it in available }?.let(available::indexOf)
            val start = lastUsed?.let { (it + 1) % available.size } ?: 0
            return List(previous.size) { available[(start + it) % available.size] }
        }
        val used = HashSet<String>()
        val result = MutableList<String?>(previous.size) { null }

        previous.forEachIndexed { index, ip ->
            if (ip != null && ip in available && used.add(ip)) {
                result[index] = ip
            }
        }

        val remaining = available.iterator()
        for (index in result.indices) {
            if (result[index] != null) continue
            while (remaining.hasNext()) {
                val candidate = remaining.next()
                if (used.add(candidate)) {
                    result[index] = candidate
                    break
                }
            }
        }
        return result
    }
}
