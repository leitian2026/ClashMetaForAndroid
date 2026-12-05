package com.github.kr328.clash.design.custom

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyIpHomeState
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.design.R
import com.google.android.material.color.MaterialColors

/**
 * CUSTOM #180: the status card at the top of the country-IP page. Its text is either a short message (scanning, saved, running…)
 * or the result: the same three lines as the home card (result, newest change, time). Under it the row that opens the write
 * history. The card is hidden while it has nothing to show.
 */
internal class ProxyIpStatusCard(private val context: Context, openHistory: () -> Unit) {
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt()

    private val text = TextView(context).apply {
        textSize = 14f
        setLineSpacing(dp(2).toFloat(), 1f)
        visibility = View.GONE
    }
    private val row = TextView(context).apply {
        textSize = 14f
        setTextColor(MaterialColors.getColor(context, com.google.android.material.R.attr.colorPrimary, Color.GRAY))
        setPadding(0, dp(8), 0, 0)
        visibility = View.GONE
        setOnClickListener { openHistory() }
    }
    private var lastResult: Pair<String, Long>? = null

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), 0x44808080)
        }
        visibility = View.GONE
        val width = LinearLayout.LayoutParams.MATCH_PARENT
        addView(text, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(row, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    init {
        text.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = sync()
        })
    }

    fun message(value: CharSequence) {
        text.text = value
    }

    fun message(res: Int) {
        text.setText(res)
    }

    /** Forget the result (the rule is gone): [refresh] then has nothing to redraw. */
    fun clearResult() {
        lastResult = null
    }

    fun showResult(rule: ProxyIpSourceRule?, result: String, lastAppliedAt: Long) {
        lastResult = Pair(result, lastAppliedAt)
        val now = System.currentTimeMillis()
        text.text = if (rule == null) {
            listOf(ProxyIpCountryText.decorate(ProxyIpResultText.shown(result)), ProxyIpResultText.writeTime(lastAppliedAt, now)).filter { it.isNotBlank() }.joinToString("\n")
        } else {
            ProxyIpHistoryStyle.homeLines(context, ProxyIpHomeState.of(rule.copy(lastResult = result, lastAppliedAt = lastAppliedAt), now))
        }
        renderRow(rule)
    }

    /** The history in [rule] changed: redo the "newest change" line and the history row. */
    fun refresh(rule: ProxyIpSourceRule?) {
        lastResult?.let { showResult(rule, it.first, it.second) }
        renderRow(rule)
    }

    fun renderRow(rule: ProxyIpSourceRule?) {
        val count = rule?.history?.size ?: 0
        row.text = if (count > 0) context.getString(R.string.proxy_ip_history_row, count) else context.getString(R.string.proxy_ip_history_row_empty)
        row.visibility = if (rule != null && (count > 0 || rule.lastAppliedAt > 0L)) View.VISIBLE else View.GONE
        sync()
    }

    private fun sync() {
        val hasText = !text.text.isNullOrBlank()
        text.visibility = if (hasText) View.VISIBLE else View.GONE
        view.visibility = if (hasText || row.visibility == View.VISIBLE) View.VISIBLE else View.GONE
    }
}
