package com.github.kr328.clash.design.custom

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.github.kr328.clash.core.model.ConnectionItem
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// CUSTOM (CUSTOM.md #8): "copy" button of the connection detail dialog. Runs only when the user taps it.
object ConnectionCopy {
    class Entry(val label: String, val value: String)

    /** What can be copied from this connection; empty values are left out. */
    fun entries(context: Context, item: ConnectionItem): List<Entry> {
        val list = ArrayList<Entry>(3)

        if (item.host.isNotEmpty()) {
            list.add(Entry(context.getString(R.string.connection_copy_host), item.host))
        }
        if (item.ip.isNotEmpty()) {
            list.add(Entry(context.getString(R.string.connection_copy_dest_ip), item.ip))
        }
        if (item.nodeIp.isNotEmpty()) {
            list.add(Entry(context.getString(R.string.connection_copy_node_ip), item.nodeIp))
        }

        return list
    }

    /** Copies at once when there is one entry, otherwise lets the user pick. */
    fun choose(context: Context, entries: List<Entry>) {
        if (entries.size == 1) {
            copy(context, entries[0])

            return
        }

        val lines = entries.map {
            context.getString(R.string.connection_detail_line, it.label, it.value)
        }

        MaterialAlertDialogBuilder(context)
            .setItems(lines.toTypedArray()) { _, index -> copy(context, entries[index]) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun copy(context: Context, entry: Entry) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return

        clipboard.setPrimaryClip(ClipData.newPlainText(entry.label, entry.value))

        Toast.makeText(context, R.string.connection_copied, Toast.LENGTH_SHORT).show()
    }
}
