package com.github.kr328.clash.common.custom

/** #180: decides when the "auto" target follows the profile that is active on the profiles page. */
object ProxyIpSourceTargetFollow {
    /**
     * The target profile id the page should switch to, or null to leave the page untouched.
     * A switch happens only when the active profile really changed (or [force]), it is one of the local-file
     * [targetIds], and it is not already shown. An active subscription (not a target) keeps the previous target.
     */
    fun nextTarget(
        following: Boolean,
        activeId: String?,
        lastActiveId: String?,
        targetIds: Collection<String>,
        selectedId: String?,
        force: Boolean = false,
    ): String? {
        if (!following || activeId == null) return null
        if (!force && activeId == lastActiveId) return null
        if (activeId == selectedId || activeId !in targetIds) return null
        return activeId
    }
}
