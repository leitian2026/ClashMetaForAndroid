package com.github.kr328.clash.common.custom

import android.content.Context

/** Global master switch for automatic and manual country IP application. */
object ProxyIpSourceEnabledStore {
    private const val PREFS = "custom_ip_source"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}
