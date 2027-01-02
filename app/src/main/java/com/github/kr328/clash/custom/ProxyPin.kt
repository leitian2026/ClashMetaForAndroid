package com.github.kr328.clash.custom

import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.withClash

// CUSTOM (CUSTOM.md #188): pin or unpin the long pressed node and say what happened.
internal suspend fun toggleProxyPin(design: ProxyDesign, name: String) {
    val message = when (withClash { toggleCustomPin(name) }) {
        "pinned" -> R.string.custom_pin_added
        "unpinned" -> R.string.custom_pin_removed
        "unsupported" -> R.string.custom_pin_unsupported
        else -> R.string.custom_pin_failed
    }

    design.showToast(message, ToastDuration.Long)
}
