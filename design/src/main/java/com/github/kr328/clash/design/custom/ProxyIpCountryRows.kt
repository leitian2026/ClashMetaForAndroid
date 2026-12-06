package com.github.kr328.clash.design.custom

import android.content.Context
import android.graphics.Color
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.R

/** CUSTOM #180: the country check boxes of the country IP page, moved out of ProxyIpSourceDesign unchanged. */
internal object ProxyIpCountryRows {
    fun fill(context: Context, countryRows: LinearLayout, sourceScan: ProxyServerScanner.Result?, selectedCountries: MutableSet<String>) {
        countryRows.removeAllViews()
        val scan = sourceScan ?: return
        val counts = LinkedHashMap<String, Int>()
        val unknown = ArrayList<String>()
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name).countryCode
            if (country == null) unknown += node.name
            else counts[country] = (counts[country] ?: 0) + 1
        }
        counts.forEach { (code, count) ->
            countryRows.addView(CheckBox(context).apply {
                text = context.getString(R.string.proxy_ip_source_country_count, ProxyIpCountryText.label(code), count)
                isChecked = code in selectedCountries
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedCountries.add(code) else selectedCountries.remove(code)
                }
            })
        }
        if (unknown.isNotEmpty()) {
            countryRows.addView(TextView(context).apply {
                text = context.getString(R.string.proxy_ip_source_unclassified, unknown.joinToString("、"))
                textSize = 13f
                setTextColor(Color.GRAY)
                isEnabled = false
            })
        }
    }
}
