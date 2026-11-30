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
     * An unchanged candidate pool therefore never rotates.
     */
    fun selectCountry(
        previous: List<String>,
        candidates: List<String>,
        count: Int,
        rotate: Boolean = false,
    ): CountrySelection {
        val available = candidates.distinct()
        if (available.isEmpty()) return CountrySelection(emptyList(), 0, false)
        val limit = count.coerceAtLeast(1)
        val retained = previous.distinct().filter { it in available }.take(limit).toMutableList()
        if (rotate && retained.size > 1) retained.add(retained.removeAt(0))
        else if (rotate && retained.size == 1 && available.size > 1) {
            val currentIndex = available.indexOf(retained.single())
            retained[0] = available[(currentIndex + 1) % available.size]
        }
        val selected = retained.toMutableList()
        available.forEach { ip ->
            if (selected.size < limit && ip !in selected) selected += ip
        }
        return CountrySelection(selected, (limit - selected.size).coerceAtLeast(0), true)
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
