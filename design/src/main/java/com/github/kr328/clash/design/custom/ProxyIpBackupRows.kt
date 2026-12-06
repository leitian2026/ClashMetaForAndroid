package com.github.kr328.clash.design.custom

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import android.widget.TextView
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * CUSTOM #180: asks the :background process for per-country IP counts only when a country picker is opened, and hands the
 * answer to the picker that asked. Nothing is requested while the page is just shown.
 */
internal class ProxyIpCountsGate(
    private val send: (String) -> Unit,
    private val sourceId: () -> String?,
) {
    private var pending: ((Map<String, ProxyIpBackup.IpCount>) -> Unit)? = null

    fun ask(done: (Map<String, ProxyIpBackup.IpCount>) -> Unit) {
        val id = sourceId()
        if (id == null) {
            done(emptyMap())
            return
        }
        pending = done
        send(id)
    }

    fun deliver(counts: Map<String, ProxyIpBackup.IpCount>) {
        val done = pending
        pending = null
        done?.invoke(counts)
    }
}

/** CUSTOM #180: the two backup-country buttons of the country IP page. A backup is used when a selected country has no IP at all. */
internal class ProxyIpBackupRows(
    private val context: Context,
    private val askCounts: ((Map<String, ProxyIpBackup.IpCount>) -> Unit) -> Unit,
    private val sourceNodes: () -> List<ProxyServerScanner.Node>,
    private val onChanged: () -> Unit,
) {
    var value: List<String> = emptyList()
        private set

    private val buttons = List(ProxyIpBackup.MAX) { slot ->
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false
            setOnClickListener { choose(slot) }
        }
    }

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply {
            text = "备用国家：所选国家一个 IP 都没有时，按顺序改用备用国家的 IP；原国家有 IP 后自动换回。"
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(dp(4), dp(12), 0, dp(2))
        })
        buttons.forEach { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    init { render() }

    fun set(list: List<String>) {
        value = list.filter { it.isNotBlank() }.take(ProxyIpBackup.MAX)
        render()
    }

    /** Part of the page's draft fingerprint, so a changed backup counts as an unsaved edit. */
    fun key(): String = value.joinToString(",")

    private fun render() {
        buttons.forEachIndexed { slot, button ->
            val code = value.getOrNull(slot)
            button.text = "备用国家 ${slot + 1}：" + (code?.let(ProxyIpCountryText::label) ?: "未设置")
        }
    }

    private fun choose(slot: Int) {
        val countries = sourceNodes().mapNotNull { ProxyCountryMatcher.match(it.name).countryCode }.distinct().sorted()
        askCounts { counts ->
            val others = value.filterIndexed { index, _ -> index != slot }
            val choices = countries.filter { it !in others }
            val labels = listOf("不设置") + choices.map { ProxyIpBackup.withCount(ProxyIpCountryText.label(it), it, counts) }
            MaterialAlertDialogBuilder(context)
                .setTitle("备用国家 ${slot + 1}")
                .setItems(labels.toTypedArray()) { _, index ->
                    val next = value.toMutableList()
                    while (next.size <= slot) next += ""
                    next[slot] = if (index == 0) "" else choices[index - 1]
                    set(next.filter { it.isNotEmpty() })
                    onChanged()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }
}
