package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpSelection

/** Pure hosts-mode port selection. A null result means this country cannot be applied with a port. */
object ProxyIpPortPlan {
    data class Result(
        val selected: List<String>,
        val port: String,
        val shortage: Int,
        val message: String,
    )

    data class Decision(
        val result: Result?,
        val error: String?,
    )

    /**
     * Only IPs whose source port is known and unique can be applied together with a port, so the
     * candidates are filtered to those first. The first IP (normal rotation) then fixes the port and
     * the rest rotates among candidates with that same port. With no previous IP left, the port with the most candidates wins. An error means this one country has no
     * usable IP: the caller skips just that country instead of rejecting the whole operation.
     */
    fun select(
        previous: List<String>,
        candidates: List<String>,
        sourcePorts: Map<String, Set<String>>,
        count: Int,
        keepPrevious: Boolean = false,
    ): Decision {
        val available = candidates.distinct()
        if (available.isEmpty()) return Decision(null, null)
        val usable = available.filter { sourcePorts[it]?.size == 1 }
        if (usable.isEmpty()) return Decision(null, "没有来源端口唯一的候选 IP")
        val usableSet = usable.toHashSet()
        val kept = previous.filter { it in usableSet }
        // No previous IP to stay with: the port is chosen anew, so take the port that has the most candidates.
        val first = if (kept.isEmpty()) firstOfLargestPort(usable, sourcePorts)
            else if (keepPrevious) kept.first()
            else ProxyIpSelection.selectCountry(kept, usable, count).selected.first()
        val port = sourcePorts.getValue(first).single()
        val samePort = usable.filter { sourcePorts.getValue(it).single() == port }
        val selection = if (keepPrevious) ProxyIpSelection.selectCountry(previous.filter { it in samePort }, samePort, count, keepPrevious = true)
            else ProxyIpSelection.selectCountry(previous.filter { it in samePort }, samePort, count)
        val selected = selection.selected
        val shortage = (count.coerceAtLeast(1) - selected.size).coerceAtLeast(0)
        val message = if (shortage > 0) {
            "同端口候选不足，本次写入 ${selected.size} 个（端口 $port）"
        } else {
            ""
        }
        return Decision(Result(selected, port, shortage, message), null)
    }

    /** First IP (subscription order) of the port with the most [usable] candidates; a tie goes to the port that appears first. One pass. */
    private fun firstOfLargestPort(usable: List<String>, sourcePorts: Map<String, Set<String>>): String {
        val counts = LinkedHashMap<String, Int>()
        usable.forEach { ip ->
            val port = sourcePorts.getValue(ip).single()
            counts[port] = (counts[port] ?: 0) + 1
        }
        val best = counts.entries.maxByOrNull { it.value }!!.key
        return usable.first { sourcePorts.getValue(it).single() == best }
    }
}
