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

    /** Most other ports named in the shortage message. */
    private const val MAX_OTHER_PORTS = 3
    private const val MAX_SPREAD_PORTS = 4
    private const val MAX_SPREAD_COUNTRIES = 6

    /**
     * Only IPs with at least one known source port can be applied together with a port; an IP the source lists on
     * several ports counts for each of them (the subscription really has that IP on that port). The port is chosen
     * first, then the IPs come only from that port's candidates:
     * - [fixedPort] (the port already settled for the other countries of this write) wins when this country has a
     *   candidate on it;
     * - with no previous IP left to stay with, the port with the most candidates is taken (a tie goes to the port
     *   listed first);
     * - an automatic run ([keepPrevious]) stays on [previousPort] (or the port of the first kept IP), and moves only
     *   when that port cannot fill [count] and another port can;
     * - a manual run stays on that port and rotates inside it; only when the port has nothing to rotate to (no more
     *   candidates than [count]) it moves to the next port, in listed order, that has more candidates (one that can
     *   fill [count] first).
     * An error means this one country has no usable IP: the caller skips just that country instead of rejecting the
     * whole operation. Cost: one pass over the candidates and their ports.
     */
    fun select(
        previous: List<String>,
        candidates: List<String>,
        sourcePorts: Map<String, Set<String>>,
        count: Int,
        keepPrevious: Boolean = false,
        fixedPort: String? = null,
        previousPort: String? = null,
    ): Decision {
        val available = candidates.distinct()
        if (available.isEmpty()) return Decision(null, null)
        val usable = available.filter { !sourcePorts[it].isNullOrEmpty() }
        if (usable.isEmpty()) return Decision(null, "没有可确定来源端口的候选 IP")
        val byPort = groupByPort(usable, sourcePorts)
        val usableSet = usable.toHashSet()
        val kept = previous.filter { it in usableSet }
        val limit = count.coerceAtLeast(1)
        val port = choosePort(kept, usable, byPort, sourcePorts, limit, keepPrevious, fixedPort, previousPort)
        val samePort = byPort.getValue(port)
        val samePortSet = samePort.toHashSet()
        val previousSame = previous.filter { it in samePortSet }
        val selected = ProxyIpSelection.selectCountry(previousSame, samePort, count, keepPrevious = keepPrevious).selected
        val shortage = (limit - selected.size).coerceAtLeast(0)
        val message = if (shortage > 0) {
            "同端口候选不足，本次写入 ${selected.size} 个（端口 $port）" + otherPorts(byPort, port)
        } else {
            ""
        }
        return Decision(Result(selected, port, shortage, message), null)
    }

    /**
     * One port for every country of an automatic write, chosen before any country is planned: the port that lets the
     * most countries fill [count], then the most countries with any candidate, then [previousPort], then the most
     * candidates in all; a tie goes to the port listed first. Null when no country has an IP with a known port.
     */
    fun sharedPort(
        pools: List<List<String>>,
        sourcePorts: Map<String, Set<String>>,
        count: Int,
        previousPort: String? = null,
    ): String? {
        val limit = count.coerceAtLeast(1)
        val perCountry = pools.map { groupByPort(it.distinct().filter { ip -> !sourcePorts[ip].isNullOrEmpty() }, sourcePorts) }
        val ports = LinkedHashSet<String>()
        perCountry.forEach { ports.addAll(it.keys) }
        var best: String? = null
        var bestScore: List<Int>? = null
        for (port in ports) {
            val sizes = perCountry.map { it[port]?.size ?: 0 }
            val score = listOf(
                sizes.count { it >= limit }, sizes.count { it > 0 }, if (port == previousPort) 1 else 0, sizes.sum(),
            )
            if (bestScore == null || compareScores(score, bestScore) > 0) {
                best = port
                bestScore = score
            }
        }
        return best
    }

    private fun compareScores(a: List<Int>, b: List<Int>): Int {
        for (index in a.indices) if (a[index] != b[index]) return a[index].compareTo(b[index])
        return 0
    }

    private fun choosePort(
        kept: List<String>,
        usable: List<String>,
        byPort: Map<String, List<String>>,
        sourcePorts: Map<String, Set<String>>,
        limit: Int,
        keepPrevious: Boolean,
        fixedPort: String?,
        previousPort: String?,
    ): String {
        if (fixedPort != null && fixedPort in byPort) return fixedPort
        if (kept.isEmpty()) return largest(byPort)
        if (!keepPrevious) return manualPort(kept, byPort, sourcePorts, limit, previousPort)
        val keptSet = kept.toHashSet()
        val stay = previousPort?.takeIf { port -> byPort[port]?.any { it in keptSet } == true }
            ?: portOf(kept.first(), byPort, sourcePorts)
        if (byPort.getValue(stay).size >= limit) return stay
        val filling = byPort.filter { (port, ips) -> port != stay && ips.size >= limit }
        return if (filling.isEmpty()) stay else largest(filling)
    }

    /** Manual "next batch": stay on the port and rotate inside it; move on only when there is nothing to rotate to. */
    private fun manualPort(
        kept: List<String>,
        byPort: Map<String, List<String>>,
        sourcePorts: Map<String, Set<String>>,
        limit: Int,
        previousPort: String?,
    ): String {
        val stay = previousPort?.takeIf { it in byPort } ?: portOf(kept.first(), byPort, sourcePorts)
        val size = byPort.getValue(stay).size
        if (size > limit) return stay
        val bigger = byPort.filter { (port, ips) -> port != stay && ips.size > size }
        if (bigger.isEmpty()) return stay
        val order = byPort.keys.toList()
        val from = order.indexOf(stay) + 1
        val next = List(order.size) { order[(from + it) % order.size] }.filter { it in bigger }
        return next.firstOrNull { bigger.getValue(it).size >= limit } ?: next.first()
    }

    /** The IPs of [ips] that the source lists on [port]; the others cannot be written with it. */
    fun keepOnPort(ips: List<String>, sourcePorts: Map<String, Set<String>>, port: String): List<String> =
        ips.filter { sourcePorts[it]?.contains(port) == true }

    /** True when any of the [pools] has an IP the source lists on [port]. */
    fun hasCandidateOn(pools: List<List<String>>, sourcePorts: Map<String, Set<String>>, port: String): Boolean =
        pools.any { pool -> pool.any { sourcePorts[it]?.contains(port) == true } }

    /** How long the same port must stay wanted before a move nothing forces is made. */
    const val HOLD_MS = 10 * 60 * 1000L

    /**
     * What an automatic run does about a wanted port change: [port] is the port to use now (null: no wish), [pending]
     * and [since] are what to remember for the next run, [waitMs] how much longer a held move still waits.
     */
    data class Hold(val port: String?, val pending: String, val since: Long = 0L, val waitMs: Long = 0L)

    /**
     * A move to another port that nothing forces (the current port still has candidates) is made only when the same
     * port has been wanted for [HOLD_MS] ([pending] since [since]), so a candidate count that wobbles between runs
     * does not make the port jump back and forth. A manual run, an unknown current port, or a current port with no
     * candidate left moves at once. A [since] in the future (the clock moved) starts the wait again.
     */
    fun settlePort(
        desired: String?, current: String?, currentHasCandidates: Boolean,
        pending: String, since: Long, now: Long, manual: Boolean,
    ): Hold {
        if (desired == null) return Hold(null, "")
        if (manual || current == null || desired == current || !currentHasCandidates) return Hold(desired, "")
        val started = if (pending == desired && since in 1..now) since else now
        val left = HOLD_MS - (now - started)
        return if (left <= 0L) Hold(desired, "") else Hold(current, desired, started, left)
    }

    /**
     * "US 443×5、8443×2；JP 443×3；本次用 443": how many candidates each country has per port (an IP on several ports
     * counts for each; the biggest [MAX_SPREAD_PORTS] ports, at most [MAX_SPREAD_COUNTRIES] countries). Empty when no
     * country has an IP with a known port. One pass over the candidates.
     */
    fun spread(countries: List<Pair<String, List<String>>>, sourcePorts: Map<String, Set<String>>, used: String?): String {
        val lines = countries.mapNotNull { (country, pool) ->
            val byPort = groupByPort(pool.distinct().filter { !sourcePorts[it].isNullOrEmpty() }, sourcePorts)
            if (byPort.isEmpty()) return@mapNotNull null
            val ports = byPort.entries.sortedByDescending { it.value.size }
            val shown = ports.take(MAX_SPREAD_PORTS).joinToString("、") { "${it.key}×${it.value.size}" }
            "$country $shown" + if (ports.size > MAX_SPREAD_PORTS) " 等" else ""
        }
        if (lines.isEmpty()) return ""
        val more = if (lines.size > MAX_SPREAD_COUNTRIES) "；等 ${lines.size} 个国家" else ""
        val tail = if (used.isNullOrEmpty()) "" else "；本次用 $used"
        return lines.take(MAX_SPREAD_COUNTRIES).joinToString("；") + more + tail
    }

    /** Candidates per port, ports in the order they first appear, IPs in candidate order. */
    private fun groupByPort(usable: List<String>, sourcePorts: Map<String, Set<String>>): LinkedHashMap<String, MutableList<String>> {
        val byPort = LinkedHashMap<String, MutableList<String>>()
        usable.forEach { ip -> sourcePorts.getValue(ip).forEach { port -> byPort.getOrPut(port) { ArrayList() }.add(ip) } }
        return byPort
    }

    /** The port with the most candidates; the first one listed on a tie. */
    private fun largest(byPort: Map<String, List<String>>): String = byPort.entries.maxByOrNull { it.value.size }!!.key

    /** Of the ports one IP is listed on, the one with the most candidates (the first listed on a tie). */
    private fun portOf(ip: String, byPort: Map<String, List<String>>, sourcePorts: Map<String, Set<String>>): String {
        val own = sourcePorts.getValue(ip)
        return byPort.entries.filter { it.key in own }.maxByOrNull { it.value.size }!!.key
    }

    /** "；其他端口候选：8443 有 5 个、2053 有 2 个" (the biggest few), or "" when there is no other port. */
    private fun otherPorts(byPort: Map<String, List<String>>, port: String): String {
        val others = byPort.entries.filter { it.key != port }.sortedByDescending { it.value.size }
        if (others.isEmpty()) return ""
        val shown = others.take(MAX_OTHER_PORTS).joinToString("、") { "${it.key} 有 ${it.value.size} 个" }
        return "；其他端口候选：" + shown + if (others.size > MAX_OTHER_PORTS) " 等" else ""
    }
}
