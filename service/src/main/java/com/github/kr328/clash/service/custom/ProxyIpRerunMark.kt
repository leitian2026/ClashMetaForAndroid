package com.github.kr328.clash.service.custom

/** CUSTOM #180: pure rules for the persisted rerun marker; "target", "core" or empty (none). */
object ProxyIpRerunMark {
    const val TARGET = "target"
    const val CORE = "core"

    /** Marker stored once a plan was built: success clears it, and only skipped domain nodes ask for a core rerun. */
    fun afterPlan(manual: Boolean, skippedDomains: Int): String =
        if (!manual && skippedDomains > 0) CORE else ""

    /** Marker stored when the target could not be written: a rerun keeps the marker it started from, so it never re-marks itself. */
    fun afterBlocked(manual: Boolean, retry: Boolean, current: String): String =
        if (manual) "" else if (retry) current else TARGET
}
