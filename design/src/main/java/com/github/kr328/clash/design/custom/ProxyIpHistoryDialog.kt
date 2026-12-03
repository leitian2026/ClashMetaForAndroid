package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.UUID

// CUSTOM (CUSTOM.md #180): the write history of one country-IP rule. Opened by a tap on the status text of the rule
// page; the small rule file is read only then (the page's own copy of the rule may be older than the file).
internal object ProxyIpHistoryDialog {
    fun show(context: Context, targetUuid: String?) {
        val history = runCatching { ProxyIpSourceStore.read(context, UUID.fromString(targetUuid))?.history }
            .getOrNull().orEmpty()
        val now = System.currentTimeMillis()
        val text = if (history.isEmpty()) {
            context.getString(R.string.proxy_ip_history_empty)
        } else {
            history.joinToString("\n\n") { ProxyIpHistory.format(it, now) } + "\n\n" +
                context.getString(R.string.proxy_ip_history_note, ProxyIpHistory.MAX_ENTRIES)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_history_title)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
