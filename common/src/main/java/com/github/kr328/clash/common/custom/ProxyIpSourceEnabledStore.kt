package com.github.kr328.clash.common.custom

import android.content.Context

/**
 * Global master switch for automatic and manual country IP application.
 * Only the :background process reads or writes it (the page and the backup go through ProxyIpSourceBridge):
 * SharedPreferences are cached per process, so a second writer would leave this process reading an old value.
 */
object ProxyIpSourceEnabledStore {
    const val PREFS = "custom_ip_source"
    const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}
