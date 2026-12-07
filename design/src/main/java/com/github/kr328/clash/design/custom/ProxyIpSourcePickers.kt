package com.github.kr328.clash.design.custom

import android.content.Context
import android.text.InputType
import android.widget.EditText
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.Toast

/** Small dialogs used by the country IP source editor. */
internal object ProxyIpSourcePickers {
    /** CUSTOM #180: first item "自动" (follow the node chosen on the proxy page), then the target's hosts keys, then manual input. */
    fun chooseHostsKey(
        context: Context,
        keys: List<ProxyHostsKeyScanner.Key>,
        selected: String,
        auto: Boolean,
        onAuto: () -> Unit,
        onSelected: (String) -> Unit,
    ) {
        val choices = keys.filter { it.supported }.map { it.name }.distinct()
        val labels = listOf(if (auto) "$AUTO_LABEL ✓" else AUTO_LABEL) +
            choices.map { key -> if (!auto && key == selected) "$key ✓" else key } +
            context.getString(R.string.proxy_ip_source_manual_input)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_choose_hosts_key)
            .setItems(labels.toTypedArray()) { _, index ->
                when {
                    index == 0 -> onAuto()
                    index <= choices.size -> onSelected(choices[index - 1])
                    else -> enterHostsKey(context, if (auto) "" else selected, onSelected)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private const val AUTO_LABEL = "自动（跟随代理页选中节点）"

    fun enterHostsKey(context: Context, current: String, onSelected: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setText(current)
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_manual_hosts_key)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSelected)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun chooseAutomaticTarget(context: Context, onSelected: () -> Unit) {
        MaterialAlertDialogBuilder(context)
            .setTitle("自动跟随代理节点")
            .setMessage("使用代理页当前选中节点对应的配置 server 域名作为 Hosts 目标。")
            .setPositiveButton(android.R.string.ok) { _, _ -> onSelected() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun chooseCountries(
        context: Context, countries: List<String>, selected: Set<String>,
        counts: Map<String, ProxyIpBackup.IpCount> = emptyMap(), // CUSTOM #180: IPs known per country; empty shows no figure
        onResolve: ((Set<String>) -> Unit)? = null, // CUSTOM #180: "解析域名" pressed; gets the countries ticked so far
        onSelected: (Set<String>) -> Unit,
    ) {
        val choices = countries.distinct().sorted()
        val checked = BooleanArray(choices.size) { choices[it] in selected }
        fun ticked() = choices.filterIndexed { index, _ -> checked[index] }.toSet()
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_node_countries_section)
            .setMultiChoiceItems(choices.map { ProxyIpBackup.withCount(ProxyIpCountryText.label(it), it, counts) }.toTypedArray(), checked) { _, index, value -> checked[index] = value }
            .setPositiveButton(android.R.string.ok) { _, _ -> onSelected(ticked()) }
            .setNegativeButton(R.string.cancel, null)
        if (onResolve != null && ProxyIpBackup.hasUnresolved(counts)) dialog.setNeutralButton("解析域名") { _, _ -> onResolve(ticked()) }
        dialog.show()
    }

    fun chooseCountry(context: Context, current: String?, onSelected: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            hint = "US"
            setText(current.orEmpty())
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_select_country)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                input.text.toString().trim().uppercase().takeIf {
                    it.length == 2 && it.all(Char::isLetter)
                }?.let(onSelected)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
