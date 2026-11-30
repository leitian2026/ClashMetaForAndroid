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
     * the rest rotates among candidates with that same port. An error means this one country has no
     * usable IP: the caller skips just that country instead of rejecting the whole operation.
     */
    fun select(
        previous: List<String>,
        candidates: List<String>,
        sourcePorts: Map<String, Set<String>>,
        count: Int,
        rotate: Boolean = false,
    ): Decision {
        val available = candidates.distinct()
        if (available.isEmpty()) return Decision(null, null)
        val usable = available.filter { sourcePorts[it]?.size == 1 }
        if (usable.isEmpty()) return Decision(null, "没有来源端口唯一的候选 IP")
        val retained = previous.filter { it in usable }.distinct().toMutableList()
        if (rotate && retained.size > 1) retained.add(retained.removeAt(0))
        else if (rotate && retained.size == 1 && usable.size > 1) {
            val currentIndex = usable.indexOf(retained.single())
            retained[0] = usable[(currentIndex + 1) % usable.size]
        }
        val first = retained.firstOrNull() ?: usable.first()
        val port = sourcePorts.getValue(first).single()
        val samePort = usable.filter { sourcePorts.getValue(it).single() == port }
        val previousSamePort = retained.filter { it in samePort }
        val selection = ProxyIpSelection.selectCountry(previousSamePort, samePort, count)
        val selected = selection.selected
        val shortage = (count.coerceAtLeast(1) - selected.size).coerceAtLeast(0)
        val message = if (shortage > 0) {
            "同端口候选不足，本次写入 ${selected.size} 个（端口 $port）"
        } else {
            ""
        }
        return Decision(Result(selected, port, shortage, message), null)
    }
}
