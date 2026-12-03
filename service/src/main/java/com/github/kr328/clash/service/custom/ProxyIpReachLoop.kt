package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import java.io.File

/**
 * #180: what the pre-apply reachability check found for one run. Handed to the locked planning step like a
 * pre-resolution (see [ProxyIpPreResolved.takeReach]); it is used only when the planning step asks for exactly the same
 * target, followed node and file stamps, and it is never kept after the operation. No Android dependency.
 */
internal class ProxyIpReachResult(
    val key: Key,
    /** IPs that failed the check: they are no longer candidates. */
    val excluded: Set<String>,
    val tested: Int,
    val failed: Int,
    /** The test limit was reached before every chosen IP was tested: nothing is written. */
    val capped: Boolean = false,
) {
    data class Key(
        val targetUuid: String,
        val hostsDomain: String,
        val source: ProxyIpResolveCache.Stamp,
        val target: ProxyIpResolveCache.Stamp,
    ) {
        companion object {
            fun of(rule: ProxyIpSourceRule, sourceFile: File, targetFile: File): Key = Key(
                rule.targetUuid, rule.hostsDomain,
                ProxyIpResolveCache.Stamp(rule.sourceUuid, sourceFile.lastModified(), sourceFile.length()),
                ProxyIpResolveCache.Stamp(rule.targetUuid, targetFile.lastModified(), targetFile.length()),
            )
        }
    }
}

/** The candidates without the IPs that failed the reachability check (the pools of every country). */
internal fun CandidateData.without(excluded: Set<String>): CandidateData =
    if (excluded.isEmpty()) this else copy(ips = ips.mapValues { (_, pool) -> pool.filter { it !in excluded } })

/**
 * #180: the pure part of the pre-apply reachability check. It plans, tests only the IPs the plan is about to write that
 * were not written before, drops the ones that fail and plans again, so a dead IP is replaced by the next candidate.
 * IPs kept from the last write and candidates the plan does not pick are never tested. No Android dependency.
 */
internal object ProxyIpReachLoop {
    enum class Verdict { PASS, FAIL, UNTESTABLE }

    enum class Status { DONE, CAPPED, UNTESTABLE, PLAN_FAILED }

    class Outcome(val status: Status, val excluded: Set<String>, val tested: Int, val failed: Int)

    const val CAP_FACTOR = 3
    const val MIN_CAP = 6
    private const val MAX_ROUNDS = 50

    /** At most this many IPs are tested in one run: the number wanted times three, never fewer than six. */
    fun cap(wanted: Int): Int = maxOf(wanted * CAP_FACTOR, MIN_CAP)

    /**
     * [previous]: the IPs written last time per key (country in hosts mode, node name in server mode).
     * [plan]: the IPs the run would write per key when [excluded] IPs are no candidates; null when planning failed.
     * [test]: asks whether one IP of one key works.
     */
    fun run(
        previous: Map<String, List<String>>,
        plan: (Set<String>) -> Map<String, List<String>>?,
        test: (String, String) -> Verdict,
    ): Outcome {
        val excluded = LinkedHashSet<String>()
        val passed = HashSet<Pair<String, String>>()
        var tested = 0
        var failed = 0
        var limit = 0
        repeat(MAX_ROUNDS) { round ->
            val chosen = plan(excluded) ?: return Outcome(Status.PLAN_FAILED, excluded, tested, failed)
            val fresh = chosen.flatMap { (key, ips) ->
                ips.filter { it !in previous[key].orEmpty() && (key to it) !in passed }.map { key to it }
            }
            if (fresh.isEmpty()) return Outcome(Status.DONE, excluded, tested, failed)
            if (round == 0) limit = cap(fresh.size)
            var anyFailed = false
            for ((key, ip) in fresh) {
                if (tested >= limit) return Outcome(Status.CAPPED, excluded, tested, failed)
                when (test(key, ip)) {
                    Verdict.UNTESTABLE -> return Outcome(Status.UNTESTABLE, excluded, tested, failed)
                    Verdict.PASS -> passed.add(key to ip)
                    Verdict.FAIL -> {
                        excluded.add(ip)
                        failed++
                        anyFailed = true
                    }
                }
                tested++
            }
            if (!anyFailed) return Outcome(Status.DONE, excluded, tested, failed)
        }
        return Outcome(Status.CAPPED, excluded, tested, failed)
    }

    /**
     * The node of the target config the IPs of [key] are tested through: the key itself in server mode; the followed
     * node in automatic hosts mode; the first node whose server is the hosts key otherwise. Null when none is there.
     */
    fun testNode(rule: ProxyIpSourceRule, key: String, scan: ProxyServerScanner.Result): String? {
        val nodes = scan.nodes
        return when {
            rule.mode == ProxyIpSourceRule.Mode.Server -> key.takeIf { name -> nodes.any { it.name == name } }
            rule.hostsAutoTarget -> rule.hostsDomain.takeIf { name -> nodes.any { it.name == name } }
            else -> {
                val domain = rule.hostsDomain.trim().trimEnd('.')
                nodes.firstOrNull { it.server.trim().trimEnd('.').equals(domain, ignoreCase = true) }?.name
            }
        }
    }
}
