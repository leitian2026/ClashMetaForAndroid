package com.github.kr328.clash.common.custom

/** Stable, subscription-order-preserving IP selection for country-based proxy updates. */
object ProxyIpSelection {
    data class CountrySelection(
        val selected: List<String>,
        val shortage: Int,
        val hasCandidates: Boolean,
    )

    /**
     * Keeps previous IPs that still occur in the current subscription, then fills from
     * subscription order. An empty candidate list means the caller must retain the target value.
     */
    fun selectCountry(
        previous: List<String>,
        candidates: List<String>,
        count: Int,
    ): CountrySelection {
        val available = candidates.distinct()
        if (available.isEmpty()) return CountrySelection(emptyList(), 0, false)

        val limit = count.coerceAtLeast(1)
        if (available.size <= limit) {
            return CountrySelection(available, (limit - available.size).coerceAtLeast(0), true)
        }
        val previousLast = previous.lastOrNull()?.let(available::indexOf)?.takeIf { it >= 0 }
        val start = previousLast?.let { (it + 1) % available.size } ?: 0
        val selected = List(limit) { offset -> available[(start + offset) % available.size] }
        return CountrySelection(selected, 0, true)
    }

    /**
     * Assigns one current subscription IP per target node. Existing assignments are kept
     * when still available; remaining nodes are filled in target order and subscription order.
     * A null result means there was no unused candidate and the caller must keep that node's
     * original server value.
     */
    fun selectServerAssignments(
        previous: List<String?>,
        candidates: List<String>,
    ): List<String?> {
        val available = candidates.distinct()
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
