package com.github.kr328.clash.custom

import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.withClash

// CUSTOM (CUSTOM.md #188): pin or unpin the long pressed node and say what happened.
internal suspend fun toggleProxyPin(design: ProxyDesign, name: String) {
    val result = withClash { toggleCustomPin(name) }

    if (result == "pinned" || result == "unpinned") {
        design.setPinned(name, result == "pinned")
    }

    val message = when (result) {
        "pinned" -> R.string.custom_pin_added
        "unpinned" -> R.string.custom_pin_removed
        "unsupported" -> R.string.custom_pin_unsupported
        else -> R.string.custom_pin_failed
    }

    design.showToast(message, ToastDuration.Long)
}

// CUSTOM (CUSTOM.md #188): read once when the proxy page starts.
internal suspend fun loadProxyPins(design: ProxyDesign) {
    design.setPins(withClash { queryCustomPins() }.split('\n').filter { it.isNotEmpty() }.toSet())
}
