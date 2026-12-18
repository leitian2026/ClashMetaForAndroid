package com.github.kr328.clash.design.custom

import android.content.Context
import android.text.InputType
import android.widget.EditText
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Small dialogs used by the country IP source editor. */
internal object ProxyIpSourcePickers {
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
