package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpSelection

/** Pure hosts-mode port selection. A null result means the whole operation must be rejected. */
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
     * Selects the first IP using the normal rotation, fixes its uniquely known source port,
     * then rotates only among subscription candidates with that same unambiguous port.
     * Each IP maps to every observed source port so conflicting duplicate IP entries are rejected.
     */
    fun select(
        previous: List<String>,
        candidates: List<String>,
        sourcePorts: Map<String, Set<String>>,
        count: Int,
    ): Decision {
        val firstSelection = ProxyIpSelection.selectCountry(previous, candidates, count)
        if (!firstSelection.hasCandidates) return Decision(null, null)
        val first = firstSelection.selected.first()
        val firstPorts = sourcePorts[first]
        if (firstPorts == null || firstPorts.size != 1) {
            return Decision(null, "IP $first 的来源端口无法确定，未修改")
        }
        val port = firstPorts.single()
        val samePort = candidates.distinct().filter { ip ->
            sourcePorts[ip]?.size == 1 && sourcePorts[ip]?.single() == port
        }
        val previousSamePort = previous.filter { it in samePort }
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
