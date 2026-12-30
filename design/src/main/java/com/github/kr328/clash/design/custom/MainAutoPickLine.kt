package com.github.kr328.clash.design.custom

import android.content.Context

// CUSTOM (CUSTOM.md #185): while a test runs, the subtext of the home "Proxy" card is this one line instead of
// the mode and node IP.
class MainAutoPickLine(private val context: Context) {
    private var status: AutoPickStatus? = null
    private var shown: String? = null

    /** The line to show; null when nothing is being tested. */
    fun status(value: AutoPickStatus?): String? {
        status = value
        shown = value?.text(context)
        return shown
    }

    /** For the 1 s ticker: null unless a test is running and its text changed. */
    fun tick(): String? {
        val next = status?.text(context) ?: return null
        if (next == shown) return null
        shown = next
        return next
    }
}
