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
        if (!following || !activeChanged(activeId, lastActiveId, force)) return null
        if (activeId == selectedId || activeId !in targetIds) return null
        return activeId
    }

    /** True when the profile lists should be re-read: the active profile changed (or [force]). Never polls. */
    fun activeChanged(activeId: String?, lastActiveId: String?, force: Boolean): Boolean =
        activeId != null && (force || activeId != lastActiveId)

    /** True when "auto" is on but the active profile is not a local file, so the previous target is kept. */
    fun holding(following: Boolean, activeId: String?, targetIds: Collection<String>): Boolean =
        following && activeId != null && activeId !in targetIds

    /** The subscription to preselect for a target without a rule: the only one, else the most recently saved one. */
    fun defaultSourceId(sourceIds: List<String>, recentSourceId: String?): String? =
        sourceIds.singleOrNull() ?: recentSourceId?.takeIf { it in sourceIds }

    /** True when a proxy group can show the current node of the target: a Selector group that contains one of the [servers]. */
    fun groupHoldsTarget(type: String, proxyNames: Sequence<String>, servers: Set<String>): Boolean =
        type == "Selector" && proxyNames.any { it in servers }

    /** The target profile id of a rule file name ("custom_ip_source_<id>.json"), or null for any other name. File names only. */
    fun ruleTargetIdOf(fileName: String, prefix: String = "custom_ip_source_", suffix: String = ".json"): String? =
        if (fileName.startsWith(prefix) && fileName.endsWith(suffix) && fileName.length > prefix.length + suffix.length)
            fileName.substring(prefix.length, fileName.length - suffix.length)
        else null

    /** A comparable fingerprint of the page's editable fields; collections and maps ignore their order. */
    fun draftKey(vararg parts: Any?): String = parts.joinToString("\u0001") { normalize(it) }

    private fun normalize(value: Any?): String = when (value) {
        null -> ""
        is Map<*, *> -> value.entries.map { normalize(it.key) to normalize(it.value) }
            .sortedBy { it.first }.joinToString("\u0002") { it.first + "=" + it.second }
        is Collection<*> -> value.map { normalize(it) }.sorted().joinToString("\u0003")
        else -> value.toString()
    }
}
