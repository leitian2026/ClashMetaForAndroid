package com.github.kr328.clash.service.custom

import android.content.Context

/** CUSTOM (#180): keep automatic Hosts targets aligned with a successful selector switch. */
internal object CarrierSwitchSelection {
    fun apply(context: Context, uuid: java.util.UUID, group: String, node: String) {
        AutoGroupSelection.store(uuid, group, node) // CUSTOM #185
        ProxyIpSourceRerun.onProxySelectionChanged(context, group, node)
    }
}
