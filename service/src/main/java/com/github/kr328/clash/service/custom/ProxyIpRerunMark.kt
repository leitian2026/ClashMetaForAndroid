package com.github.kr328.clash.service.custom

/** CUSTOM #180: pure rules for the persisted rerun marker; "target", "core" or empty (none). */
object ProxyIpRerunMark {
    const val TARGET = "target"
    const val CORE = "core"

    /** Marker stored once a plan was built. Only a normal automatic run may ask for a core rerun; a rerun never marks again. */
    fun afterPlan(manual: Boolean, retry: Boolean, skippedDomains: Int): String =
        if (!manual && !retry && skippedDomains > 0) CORE else ""

    /** Marker stored when the target could not be written. Only a normal automatic run marks the target; a rerun runs once. */
    fun afterBlocked(manual: Boolean, retry: Boolean): String =
        if (manual || retry) "" else TARGET
}
