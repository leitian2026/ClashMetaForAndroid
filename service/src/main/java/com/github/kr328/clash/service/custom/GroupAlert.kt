package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.R
import org.json.JSONObject

// CUSTOM (CUSTOM.md #185): the group test notices, as the home card and the notification show them.
data class GroupAlert(
    val over: Int = 0,
    val names: String = "",
    val stopped: String = "",
) {
    fun lines(context: Context): List<String> = listOfNotNull(
        if (over > 0) context.getString(R.string.custom_group_test_over, names, over) else null,
        if (stopped.isNotEmpty()) context.getString(R.string.custom_group_test_stopped, stopped) else null,
    )

    fun keys(): Set<String> = GroupAlertKeys.of(if (over > 0) names else "", stopped)

    companion object {
        /** [json]: the answer to the auto pick query; null (not running, not readable) gives no notice. */
        fun parse(json: String?): GroupAlert = runCatching {
            val o = JSONObject(json!!)

            GroupAlert(o.optInt("over"), o.optString("names"), o.optString("stopped"))
        }.getOrDefault(GroupAlert())
    }
}
