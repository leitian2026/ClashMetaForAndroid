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
    val excluded: Set<String> = emptySet(),
    val tested: Int = 0,
    val failed: Int = 0,
    /** The test limit was reached before every chosen IP was tested: nothing is written. */
    val capped: Boolean = false,
    /** How many of [failed] came from the short memory instead of a request. */
    val remembered: Int = 0,
    /** Why the check could not be made (a blocking verdict); nothing is written then. */
    val blocked: ProxyIpReachLoop.Verdict? = null,
    /** The node the core did not know, for the message of [ProxyIpReachLoop.Verdict.BLOCKED_NODE_MISSING]. */
    val detail: String = "",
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

/**
 * The candidates without what failed the reachability check. An entry is an IP, or "ip:port" when ports are written
 * too: such an IP failed only with that port, so it stays a candidate of its other ports (IPv4 has no colon, so the
 * two forms cannot be mixed up).
 */
internal fun CandidateData.without(excluded: Set<String>): CandidateData {
    if (excluded.isEmpty()) return this
    val deadIps = excluded.filter { ':' !in it }.toHashSet()
    val deadPorts = HashMap<String, MutableSet<String>>()
    excluded.filter { ':' in it }.forEach { entry -> deadPorts.getOrPut(entry.substringBeforeLast(':')) { HashSet() }.add(entry.substringAfterLast(':')) }
    val liveIps = if (deadIps.isEmpty()) ips else ips.mapValues { (_, pool) -> pool.filter { it !in deadIps } }
    val livePorts = if (deadPorts.isEmpty()) sourcePorts else sourcePorts.mapValues { (ip, ports) -> deadPorts[ip]?.let { ports - it } ?: ports }
    return copy(ips = liveIps, sourcePorts = livePorts)
}

/**
 * #180: the pure part of the pre-apply reachability check. It plans, tests only the IPs the plan is about to write that
 * were not written before (a manual run passes no "before", so it tests the kept ones too), drops the ones that fail and
 * plans again, so a dead IP is replaced by the next candidate. Candidates the plan does not pick are never tested. The
 * IPs of one round are tested [PARALLEL] at a time. No Android dependency.
 */
internal object ProxyIpReachLoop {
    /** The answer for one IP; every BLOCKED_ value means the check could not be made (nothing is written). */
    enum class Verdict {
        PASS, FAIL, FAIL_KNOWN,
        BLOCKED_CORE, BLOCKED_OFFLINE, BLOCKED_SCREEN, BLOCKED_NODE_MISSING, BLOCKED_NO_NODE, BLOCKED_NO_ANSWER,
    }

    enum class Status { DONE, CAPPED, UNTESTABLE, PLAN_FAILED }

    class Outcome(val status: Status, val excluded: Set<String>, val tested: Int, val failed: Int, val remembered: Int, val blocker: Verdict?)

    const val CAP_FACTOR = 3
    const val MIN_CAP = 6
    const val PARALLEL = 3
    private const val MAX_ROUNDS = 50

    /** At most this many IPs are tested in one run: the number wanted times three, never fewer than six. */
    fun cap(wanted: Int): Int = maxOf(wanted * CAP_FACTOR, MIN_CAP)

    /**
     * [previous]: the IPs written last time per key (country in hosts mode, node name in server mode); empty = test all.
     * [plan]: the IPs the run would write per key when [excluded] IPs are no candidates; null when planning failed.
     * [testAll]: asks whether each (key, IP) of a chunk works; the answers come in the same order.
     */
    fun run(
        previous: Map<String, List<String>>,
        plan: (Set<String>) -> Map<String, List<String>>?,
        testAll: (List<Pair<String, String>>) -> List<Verdict>,
    ): Outcome = runWith(previous, plan, PortView.NONE, testAll)

    /**
     * How the loop sees the port written with each key (country in hosts mode): [tag] names an IP together with that
     * port ("ip:port", or just the IP when no port is written), so a failure or a pass counts only for that port;
     * [moved] says the plan moves the key to another port than the target carries now, which makes the IPs written
     * before untested again.
     */
    class PortView(val tag: (key: String, ip: String) -> String, val moved: (key: String) -> Boolean) {
        companion object {
            val NONE = PortView({ _, ip -> ip }, { false })
        }
    }

    fun runWith(
        previous: Map<String, List<String>>,
        plan: (Set<String>) -> Map<String, List<String>>?,
        ports: PortView,
        testAll: (List<Pair<String, String>>) -> List<Verdict>,
    ): Outcome {
        val excluded = LinkedHashSet<String>()
        val passed = HashSet<Pair<String, String>>()
        var tested = 0
        var failed = 0
        var remembered = 0
        var limit = 0
        fun outcome(status: Status, blocker: Verdict? = null) = Outcome(status, excluded, tested, failed, remembered, blocker)
        repeat(MAX_ROUNDS) { round ->
            val chosen = plan(excluded) ?: return outcome(Status.PLAN_FAILED)
            val fresh = chosen.flatMap { (key, ips) ->
                val written = if (ports.moved(key)) emptyList() else previous[key].orEmpty()
                ips.filter { it !in written && (key to ports.tag(key, it)) !in passed }.map { key to it }
            }
            if (fresh.isEmpty()) return outcome(Status.DONE)
            if (round == 0) limit = cap(fresh.size)
            val batch = fresh.take((limit - tested).coerceAtLeast(0))
            var anyFailed = false
            for (chunk in batch.chunked(PARALLEL)) {
                val verdicts = testAll(chunk)
                for (index in chunk.indices) {
                    val (key, ip) = chunk[index]
                    when (val verdict = verdicts.getOrNull(index) ?: Verdict.BLOCKED_NO_ANSWER) {
                        Verdict.PASS -> {
                            passed.add(key to ports.tag(key, ip))
                            tested++
                        }
                        Verdict.FAIL, Verdict.FAIL_KNOWN -> {
                            excluded.add(ports.tag(key, ip))
                            failed++
                            tested++
                            if (verdict == Verdict.FAIL_KNOWN) remembered++
                            anyFailed = true
                        }
                        else -> return outcome(Status.UNTESTABLE, verdict)
                    }
                }
            }
            if (batch.size < fresh.size) return outcome(Status.CAPPED)
            if (!anyFailed) return outcome(Status.DONE)
        }
        return outcome(Status.CAPPED)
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

/** #180: what a run says and does when the check could not be made. No Android dependency. */
internal object ProxyIpReachBlocks {
    fun message(verdict: ProxyIpReachLoop.Verdict, detail: String): String = when (verdict) {
        ProxyIpReachLoop.Verdict.BLOCKED_CORE -> "核心未载入，无法经节点测试 IP，本次不应用，核心载入后补应用"
        ProxyIpReachLoop.Verdict.BLOCKED_OFFLINE -> "没有网络，无法经节点测试 IP，本次不应用，网络恢复后补应用"
        ProxyIpReachLoop.Verdict.BLOCKED_SCREEN -> "息屏中，亮屏后再经节点测试 IP，本次不应用"
        ProxyIpReachLoop.Verdict.BLOCKED_NODE_MISSING ->
            "目标节点「$detail」不在核心已载入的配置里（目标配置可能不是当前激活的），无法测试，本次不应用"
        ProxyIpReachLoop.Verdict.BLOCKED_NO_NODE -> "没有可用来测试的目标节点（hosts 键没有节点使用，或节点已不存在），本次不应用"
        ProxyIpReachLoop.Verdict.BLOCKED_NO_ANSWER -> "核心没有回应节点测试，本次不应用"
        else -> ""
    }

    /** The run is marked to be applied later (when the core is loaded, the network is back or the screen is on). */
    fun waits(verdict: ProxyIpReachLoop.Verdict): Boolean = when (verdict) {
        ProxyIpReachLoop.Verdict.BLOCKED_CORE, ProxyIpReachLoop.Verdict.BLOCKED_OFFLINE,
        ProxyIpReachLoop.Verdict.BLOCKED_SCREEN, ProxyIpReachLoop.Verdict.BLOCKED_NODE_MISSING -> true
        else -> false
    }

    /** The mark stays even on a run that was itself a re-run: the screen-on event is what brings the next one. */
    fun sticky(verdict: ProxyIpReachLoop.Verdict): Boolean = verdict == ProxyIpReachLoop.Verdict.BLOCKED_SCREEN
}
