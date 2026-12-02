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

    /** A rule follows only [followGroup] when it is set; an empty value follows every group. */
    fun groupMatches(followGroup: String, selectedGroup: String): Boolean =
        followGroup.isEmpty() || followGroup == selectedGroup

    /** The few fields of an automatic hosts rule that decide whether a selection event can matter. */
    data class FollowEntry(val hostsDomain: String, val followGroup: String, val pendingRerun: String)

    /**
     * Cheap pre-check without reading the target config: false when every rule would ignore or keep for this event,
     * so the caller can skip starting a thread and reading files. True never means a rule will really follow.
     */
    fun anyMayAct(entries: List<FollowEntry>, selectedGroup: String, selectedName: String): Boolean {
        if (selectedName.isBlank()) return false
        return entries.any {
            groupMatches(it.followGroup, selectedGroup) && !(selectedName == it.hostsDomain && it.pendingRerun.isEmpty())
        }
    }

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
