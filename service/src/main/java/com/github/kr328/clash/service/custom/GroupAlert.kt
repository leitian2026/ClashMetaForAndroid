package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.R
import org.json.JSONObject

// CUSTOM (CUSTOM.md #185): the group test notices, as the home card and the notification show them.
data class GroupAlert(
    val over: Int = 0,
    val names: String = "",
    val stopped: String = "",
    val stop: Int = 0,
    val missed: String = "",
) {
    fun lines(context: Context): List<String> = listOfNotNull(
        if (stop > 0 && missed.isNotEmpty()) context.getString(R.string.custom_group_test_missed, stop, missed) else null,
        if (over > 0) context.getString(R.string.custom_group_test_over, names, over) else null,
        if (stopped.isNotEmpty()) context.getString(R.string.custom_group_test_stopped, stopped) else null,
    )

    fun keys(): Set<String> = GroupAlertKeys.of(if (over > 0) names else "", stopped, if (stop > 0) missed else "")

    companion object {
        /** [json]: the answer to the auto pick query; null (not running, not readable) gives no notice. */
        fun parse(json: String?): GroupAlert = runCatching {
            val o = JSONObject(json!!)

            GroupAlert(
                o.optInt("over"), o.optString("names"), o.optString("stopped"),
                o.optInt("stop"), o.optString("missed"),
            )
        }.getOrDefault(GroupAlert())
    }
}
