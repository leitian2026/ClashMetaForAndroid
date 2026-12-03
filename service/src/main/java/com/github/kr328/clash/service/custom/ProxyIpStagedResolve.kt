package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpSourceRule

/**
 * #180: staged domain resolving for automatic runs. A country needs only [Need.count] IPs and its previous IPs to be
 * found again, so domains are asked in node order, a few at a time, until every country is covered, instead of all
 * domains of the country at once. The first stage asks only as many domains as the country needs IPs (and has previous
 * IPs); later stages ask [BATCH] at a time. Manual runs keep resolving everything (rotation needs the whole pool).
 * A country's pool is trusted only up to the first domain that was not asked yet, so the staged pool is always a
 * leading part of the full pool and the planner picks exactly what it would have picked from the full pool.
 * No Android dependency.
 */
internal object ProxyIpStagedResolve {
    const val BATCH = 8

    /** One pool entry of a country in node order: a domain to resolve, or a literal public IPv4. */
    class Item(val domain: String?, val literal: String?)

    class Need(val order: List<Item>, val previous: List<String>, val count: Int)

    /**
     * Only automatic runs of a hosts rule without port handling are staged; everything else resolves in full. A rule with
     * the reachability check resolves in full too: a dead IP is replaced by the next candidate of the whole pool.
     */
    fun eligible(rule: ProxyIpSourceRule, manual: Boolean): Boolean =
        !manual && rule.mode == ProxyIpSourceRule.Mode.Hosts && !rule.applyPort && !rule.reachCheck

    private fun trustedPool(need: Need, resolved: Map<String, List<String>>, known: Set<String>): Set<String> {
        val pool = LinkedHashSet<String>()
        for (item in need.order) {
            val domain = item.domain
            if (domain == null) {
                item.literal?.let { pool.add(it) }
            } else {
                if (domain !in known) break
                resolved[domain]?.let { pool.addAll(it) }
            }
        }
        return pool
    }

    /** True when the trusted pool holds every previous IP and at least the wanted number of IPs. */
    fun satisfied(need: Need, resolved: Map<String, List<String>>, known: Set<String>): Boolean {
        val pool = trustedPool(need, resolved, known)
        return pool.size >= need.count.coerceAtLeast(1) && pool.containsAll(need.previous)
    }

    private fun unasked(need: Need, known: Set<String>): List<String> =
        need.order.mapNotNull { it.domain }.filter { it !in known }

    /** The next domains to ask: up to [size] unasked ones, in node order, for each country that is not covered yet. */
    fun nextBatch(needs: List<Need>, resolved: Map<String, List<String>>, known: Set<String>, size: Int): List<String> =
        nextBatchBy(needs, resolved, known) { size }

    /** Like [nextBatch], with a batch size per country. */
    fun nextBatchBy(needs: List<Need>, resolved: Map<String, List<String>>, known: Set<String>, sizeOf: (Need) -> Int): List<String> {
        val out = LinkedHashSet<String>()
        needs.forEach { need ->
            if (satisfied(need, resolved, known)) return@forEach
            unasked(need, known).take(sizeOf(need).coerceAtLeast(1)).forEach { out.add(it) }
        }
        return out.toList()
    }

    /** First stage: as many domains as IPs are wanted or were written last time (a domain gives at least one IP), at most one batch. */
    private fun firstSize(need: Need, batchSize: Int): Int = minOf(batchSize, maxOf(need.count, need.previous.size, 1))

    /**
     * Runs the stages. [resolveBatch] resolves one batch (cache first, then the core). A core that is not loaded or a
     * failed query ends the stages; the countries still not covered then have an incomplete pool, which the caller
     * handles by keeping their previous values.
     */
    fun run(needs: List<Need>, batchSize: Int = BATCH, resolveBatch: (Set<String>) -> DomainResolution): DomainResolution {
        val resolved = LinkedHashMap<String, List<String>>()
        val known = HashSet<String>()
        val unresolved = LinkedHashSet<String>()
        var skipped = 0
        var failed = 0
        var queryFailed = false
        var stopped = false
        var first = true
        while (!stopped) {
            val batch = if (first) nextBatchBy(needs, resolved, known) { firstSize(it, batchSize) }
            else nextBatch(needs, resolved, known, batchSize)
            first = false
            if (batch.isEmpty()) break
            val answer = resolveBatch(batch.toSet())
            known.addAll(batch)
            resolved.putAll(answer.resolved)
            unresolved.addAll(answer.unresolved)
            failed += answer.failed
            skipped += answer.skipped
            if (answer.skipped > 0 || answer.queryFailed) {
                queryFailed = queryFailed || answer.queryFailed
                stopped = true
            }
        }
        if (stopped) {
            val rest = LinkedHashSet<String>()
            needs.filter { !satisfied(it, resolved, known) }.forEach { rest.addAll(unasked(it, known)) }
            unresolved.addAll(rest)
            if (skipped > 0) skipped += rest.size
        }
        return DomainResolution(resolved, skipped, failed, unresolved, queryFailed)
    }
}
