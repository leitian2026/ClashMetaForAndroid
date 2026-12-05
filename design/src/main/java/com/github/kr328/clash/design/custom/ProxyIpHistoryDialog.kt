package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpHistoryView
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.UUID

// CUSTOM (CUSTOM.md #180): the write history of one country-IP rule. Opened by a tap on the status text of the rule
// page; the small rule file is read only then (the page's own copy of the rule may be older than the file). The views
// (day groups, +/− IPs, tags) are in ProxyIpHistoryViews; "清空" goes to the :background process through [onClear].
internal object ProxyIpHistoryDialog {
    fun show(context: Context, targetUuid: String?, onClear: ((String) -> Unit)?) {
        val history = runCatching { ProxyIpSourceStore.read(context, UUID.fromString(targetUuid))?.history }
            .getOrNull().orEmpty()
        if (history.isEmpty() || targetUuid == null) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.proxy_ip_history_title)
                .setMessage(R.string.proxy_ip_history_empty)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_history_title)
            .setView(ProxyIpHistoryViews(context, System.currentTimeMillis()).build(history))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.proxy_ip_history_copy_all) { _, _ ->
                ProxyIpHistoryViews.copy(context, ProxyIpHistoryView.plainText(history))
            }
        // the home card passes no onClear: emptying the history is on the rule page
        if (onClear != null) builder.setNegativeButton(R.string.proxy_ip_history_clear) { _, _ -> confirmClear(context, targetUuid, history.size, onClear) }
        builder.show()
    }

    private fun confirmClear(context: Context, targetUuid: String, count: Int, onClear: (String) -> Unit) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_history_clear_title)
            .setMessage(context.getString(R.string.proxy_ip_history_clear_message, count))
            .setPositiveButton(R.string.proxy_ip_history_clear) { _, _ -> onClear(targetUuid) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
