package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.design.R
import org.json.JSONObject

// CUSTOM (CUSTOM.md #185): the groups being latency tested right now, oldest first; never empty.
data class AutoPickStatus(val items: List<Item>) {
    data class Item(val group: String, val since: Long) {
        fun seconds(): Int = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0).toInt()

        fun text(context: Context): String = context.getString(R.string.custom_auto_pick_testing, group, seconds())

        /** The group's own tab: its place says which group, so the name is left out. */
        fun tabText(context: Context): String = context.getString(R.string.custom_auto_pick_testing_tab, seconds())
    }

    val groups: Set<String> = items.mapTo(HashSet()) { it.group }

    /** One line for the home page. */
    fun text(context: Context): String {
        val first = items.first()

        return if (items.size == 1) first.text(context)
        else context.getString(R.string.custom_auto_pick_testing_more, first.group, items.size, first.seconds())
    }

    companion object {
        fun parse(raw: String): AutoPickStatus? = runCatching {
            val array = JSONObject(raw).getJSONArray("items")
            val items = List(array.length()) {
                val json = array.getJSONObject(it)

                Item(json.getString("group"), json.optLong("since"))
            }

            if (items.isEmpty()) null else AutoPickStatus(items)
        }.getOrNull()
    }
}
