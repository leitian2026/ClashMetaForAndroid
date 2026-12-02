package com.github.kr328.clash.service.custom

/** #180: pure decision for a proxy-selection event on an automatic hosts rule. No Android dependency. */
object ProxyIpSelectionGate {
    enum class Action {
        /** The chosen name is not a node of the target config (a group, DIRECT, ...): keep the stored node name. */
        IGNORE,

        /** Same node as already stored and nothing pending: nothing to write or run. */
        KEEP,

        /** Store the new node name and apply. */
        FOLLOW,
    }

    /** Wait before a selection event acts, so a quick series of node switches only acts on the last one. */
    const val DEBOUNCE_MS = 2_000L

    /** A rule follows only [followGroup] when it is set; an empty value follows every group. */
    fun groupMatches(followGroup: String, selectedGroup: String): Boolean =
        followGroup.isEmpty() || followGroup == selectedGroup

    /** The few fields of an automatic hosts rule that decide whether a selection event can matter ([targetUuid] names its rule file). */
    data class FollowEntry(val hostsDomain: String, val followGroup: String, val pendingRerun: String, val targetUuid: String = "")

    /** False when this one rule would ignore or keep for the event, so its rule file need not be read. */
    fun entryMayAct(entry: FollowEntry, selectedGroup: String, selectedName: String): Boolean =
        selectedName.isNotBlank() && groupMatches(entry.followGroup, selectedGroup) &&
            !(selectedName == entry.hostsDomain && entry.pendingRerun.isEmpty())

    /**
     * Followed groups the user never chose a node in: after a core load the core uses the config's default node there,
     * which no selection event or stored selection reports, so the core is asked once. A rule without a followGroup
     * has no group to ask about.
     */
    fun groupsToQuery(entries: List<FollowEntry>, restoredGroups: Set<String>): Set<String> =
        entries.mapNotNullTo(LinkedHashSet<String>()) { entry ->
            entry.followGroup.takeIf { it.isNotEmpty() && it !in restoredGroups }
        }

    /**
     * Cheap pre-check without reading the target config: false when every rule would ignore or keep for this event,
     * so the caller can skip starting a thread and reading files. True never means a rule will really follow.
     */
    fun anyMayAct(entries: List<FollowEntry>, selectedGroup: String, selectedName: String): Boolean =
        entries.any { entryMayAct(it, selectedGroup, selectedName) }

    /**
     * #180: true when switching from the stored node to another one changes nothing: same server (hosts key) and the same
     * hand-picked countries, a finished run exists and nothing is pending or failed. Then only the node name is stored.
     */
    fun sameKey(
        oldServer: String?, newServer: String?, oldCountries: Set<String>, newCountries: Set<String>,
        pendingRerun: String, hasWritten: Boolean, lastResult: String,
    ): Boolean {
        if (pendingRerun.isNotEmpty() || !hasWritten || !lastResult.startsWith(APPLIED_PREFIX)) return false
        if (oldCountries != newCountries) return false
        val old = oldServer?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return false
        val new = newServer?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return false
        return old.equals(new, ignoreCase = true)
    }

    /** Start of every successful result text (see ProxyIpResultText.head). */
    const val APPLIED_PREFIX = "应用完成"

    /** [isTargetNode] is only asked when the cheap checks cannot decide, because it needs the target config. */
    fun decide(
        storedName: String,
        pendingRerun: String,
        selectedName: String,
        isTargetNode: () -> Boolean,
    ): Action {
        if (selectedName.isBlank()) return Action.IGNORE
        if (selectedName == storedName && pendingRerun.isEmpty()) return Action.KEEP
        return if (isTargetNode()) Action.FOLLOW else Action.IGNORE
    }
}

/**
 * #180: numbers selection events so that only the newest queued one of its scope still runs once it gets the apply lock.
 * A rule that follows every group (empty followGroup) is superseded by any newer event; a rule that follows one group
 * only by a newer event of that group, so an event of another group never cancels it.
 */
class ProxyIpSelectionTickets {
    private var counter = 0L
    private var latestAny = 0L
    private val latestByGroup = HashMap<String, Long>()

    @Synchronized
    fun next(group: String): Long {
        counter++
        latestAny = counter
        latestByGroup[group] = counter
        return counter
    }

    @Synchronized
    fun isLatest(ticket: Long, group: String, followGroup: String): Boolean =
        if (followGroup.isEmpty()) latestAny == ticket else latestByGroup[group] == ticket
}
