package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao

/** CUSTOM (#180): keep automatic Hosts targets aligned with a successful selector switch. */
internal object CarrierSwitchSelection {
    fun apply(context: Context, uuid: java.util.UUID, group: String, node: String) {
        SelectionDao().setSelected(Selection(uuid, group, node))
        ProxyIpSourceRerun.onProxySelectionChanged(context, group, node)
    }
}
