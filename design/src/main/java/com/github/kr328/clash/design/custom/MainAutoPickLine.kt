package com.github.kr328.clash.design.custom

import android.content.Context

// CUSTOM (CUSTOM.md #185): while a test runs, the subtext of the home "Proxy" card shows it instead of the node IP.
class MainAutoPickLine(private val context: Context) {
    private var usual: String? = null
    private var status: AutoPickStatus? = null
    private var shown: String? = null

    fun usual(text: String?): String? {
        usual = text
        return current()
    }

    fun status(value: AutoPickStatus?): String? {
        status = value
        return current()
    }

    /** For the 1 s ticker: null unless a test is running and its text changed. */
    fun tick(): String? {
        if (status == null) return null
        val before = shown
        return current()?.takeIf { it != before }
    }

    private fun current(): String? {
        shown = status?.let { " · " + it.text(context) } ?: usual
        return shown
    }
}
