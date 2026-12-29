package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.design.R
import org.json.JSONObject

// CUSTOM (CUSTOM.md #185): the url-test group being tested automatically.
data class AutoPickStatus(val group: String, val since: Long) {
    fun text(context: Context): String {
        val seconds = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0).toInt()

        return context.getString(R.string.custom_auto_pick_testing, group, seconds)
    }

    companion object {
        fun parse(raw: String): AutoPickStatus? = runCatching {
            val json = JSONObject(raw)
            val group = json.optString("group")

            if (group.isEmpty()) null else AutoPickStatus(group, json.optLong("since"))
        }.getOrNull()
    }
}
