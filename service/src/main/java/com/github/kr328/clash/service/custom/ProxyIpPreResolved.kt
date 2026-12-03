package com.github.kr328.clash.service.custom

internal data class DomainResolution(
    val resolved: Map<String, List<String>>,
    /** Domains not asked because the core has not loaded a config yet. */
    val skipped: Int,
    /** Domains asked but not resolved to a usable IPv4 (or the whole query failed). */
    val failed: Int,
    /** Domains (lower case, no trailing dot) without a usable result: their countries have an incomplete pool. */
    val unresolved: Set<String>,
    /** The core query itself failed or timed out (as opposed to single domains having no usable IPv4). */
    val queryFailed: Boolean = false,
) {
    companion object {
        val EMPTY = DomainResolution(emptyMap(), 0, 0, emptySet())
    }
}

/**
 * #180: domain resolutions made before the apply lock was taken, handed to the locked planning step of the same
 * operation. It is not a cache: nothing is kept after the operation, and a failed resolution is used once like a
 * fresh one. A resolution is used only when the planning step asks for exactly the same target, source stamp and
 * domains; if the config changed meanwhile, the planning step resolves again itself. No Android dependency.
 */
internal class ProxyIpPreResolved(
    private val items: List<Item> = emptyList(),
    private val reach: List<ProxyIpReachResult> = emptyList(), // #180: the pre-apply reachability checks of the same operation
) {
    class Item(
        val targetUuid: String,
        val stamp: ProxyIpResolveCache.Stamp,
        val domains: Set<String>,
        val resolution: DomainResolution,
    )

    fun take(targetUuid: String, stamp: ProxyIpResolveCache.Stamp?, domains: Set<String>): DomainResolution? {
        if (stamp == null) return null
        return items.firstOrNull { it.targetUuid == targetUuid && it.stamp == stamp && it.domains == domains }?.resolution
    }

    /** #180: the reachability result made for exactly this target, followed node and file stamps; null when there is none. */
    fun takeReach(key: ProxyIpReachResult.Key): ProxyIpReachResult? = reach.firstOrNull { it.key == key }

    /** True when something was resolved (or checked) and nothing failed, was skipped or stayed unresolved. */
    val complete: Boolean
        get() = (items.isNotEmpty() || reach.isNotEmpty()) && items.all {
            it.resolution.skipped == 0 && it.resolution.failed == 0 && it.resolution.unresolved.isEmpty()
        }

    operator fun plus(other: ProxyIpPreResolved): ProxyIpPreResolved = ProxyIpPreResolved(items + other.items, reach + other.reach)

    companion object {
        val NONE = ProxyIpPreResolved()
    }
}
