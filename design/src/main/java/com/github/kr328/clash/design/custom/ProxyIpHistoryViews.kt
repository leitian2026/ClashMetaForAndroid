package com.github.kr328.clash.design.custom

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyIpBlock
import com.github.kr328.clash.common.custom.ProxyIpDayGroup
import com.github.kr328.clash.common.custom.ProxyIpEntryView
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpHistoryEntry
import com.github.kr328.clash.common.custom.ProxyIpHistoryView
import com.github.kr328.clash.common.custom.ProxyIpMark
import com.github.kr328.clash.design.R

/** CUSTOM #180: the views of the write history dialog; built once when it opens (at most 30 records), nothing is refreshed. */
internal class ProxyIpHistoryViews(private val context: Context, private val now: Long) {
    private val density = context.resources.displayMetrics.density
    private val palette = ProxyIpHistoryPalette(context)

    private fun dp(value: Int): Int = (value * density).toInt()

    fun build(history: List<ProxyIpHistoryEntry>): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        column.addView(label(context.getString(R.string.proxy_ip_history_summary, history.size, ProxyIpHistory.MAX_ENTRIES, ProxyIpHistory.clock(history.first().at, now)), 13f))
        ProxyIpHistoryView.groups(history, now).forEach { group ->
            column.addView(dayHeader(group))
            group.items.forEach { column.addView(entry(it)) }
        }
        column.addView(label(context.getString(R.string.proxy_ip_history_note, ProxyIpHistory.MAX_ENTRIES), 12f).apply { setPadding(0, dp(12), 0, 0) })
        return ScrollView(context).apply { addView(column) }
    }

    private fun label(text: String, size: Float): TextView = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(palette.kept)
    }

    private fun dayHeader(group: ProxyIpDayGroup): TextView = TextView(context).apply {
        text = when (group.daysAgo) {
            0 -> context.getString(R.string.proxy_ip_history_today)
            1 -> context.getString(R.string.proxy_ip_history_yesterday)
            else -> group.dateText
        }
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(14), 0, dp(2))
    }

    private fun entry(view: ProxyIpEntryView): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        box.addView(head(view))
        val body = body(view)
        if (body.isNotEmpty()) {
            box.addView(TextView(context).apply {
                text = body
                textSize = 13f
                movementMethod = LinkMovementMethod.getInstance()
                highlightColor = Color.TRANSPARENT
                setPadding(0, dp(2), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        return box
    }

    /** Time (tap: copies this record), what started the write, the node, and what changed in short. */
    private fun head(view: ProxyIpEntryView): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { copy(context, ProxyIpHistoryView.entryText(view.entry)) }
        }
        row.addView(TextView(context).apply {
            text = view.clock
            textSize = 15f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        })
        if (view.entry.trigger.isNotBlank()) row.addView(chip(view.entry.trigger))
        row.addView(TextView(context).apply {
            text = view.entry.node
            textSize = 12f
            setTextColor(palette.kept)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(context).apply {
            text = counts(view)
            textSize = 12f
            typeface = Typeface.MONOSPACE
        })
        return row
    }

    private fun chip(trigger: String): TextView {
        val color = palette.trigger(trigger)
        return TextView(context).apply {
            text = trigger
            textSize = 11f
            setTextColor(color)
            setPadding(dp(6), dp(1), dp(6), dp(1))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor((color and 0x00FFFFFF) or 0x33000000)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        }
    }

    /** "+1 −1", or "IP 未变" (with "×3" when several such writes were merged). */
    private fun counts(view: ProxyIpEntryView): CharSequence {
        val text = SpannableStringBuilder()
        if (view.noChange) {
            text.appendStyled(context.getString(R.string.proxy_ip_history_no_change) + if (view.repeat > 1) " ×" + view.repeat else "", palette.kept)
            return text
        }
        if (view.added > 0) text.appendStyled("+" + view.added, palette.added)
        if (view.removed > 0) {
            if (text.isNotEmpty()) text.append(' ')
            text.appendStyled("−" + view.removed, palette.removed)
        }
        return text
    }

    private fun body(view: ProxyIpEntryView): CharSequence {
        val text = SpannableStringBuilder()
        view.blocks.forEach { block -> appendBlock(text, block) }
        view.notes.forEach { note ->
            if (text.isNotEmpty()) text.append('\n')
            text.appendStyled(ProxyIpCountryText.decorate(note), palette.kept)
        }
        return text
    }

    private fun appendBlock(text: SpannableStringBuilder, block: ProxyIpBlock) {
        if (text.isNotEmpty()) text.append('\n')
        if (block.key.isNotBlank()) {
            val start = text.length
            text.appendStyled(ProxyIpCountryText.keyLabel(block.key), palette.kept)
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        block.rows.forEach { row ->
            if (text.isNotEmpty()) text.append('\n')
            val color = when (row.mark) {
                ProxyIpMark.Added -> palette.added
                ProxyIpMark.Removed -> palette.removed
                ProxyIpMark.Kept -> palette.kept
            }
            text.appendStyled(
                when (row.mark) {
                    ProxyIpMark.Added -> "+ "
                    ProxyIpMark.Removed -> "− "
                    ProxyIpMark.Kept -> "  "
                },
                color, mono = true,
            )
            text.appendStyled(row.ip, color, mono = true, action = { copy(context, row.ip) })
        }
        if (block.more > 0) {
            text.append('\n')
            text.appendStyled(context.getString(R.string.proxy_ip_history_more, block.more), palette.kept)
        }
    }

    /** Appends [part] with a colour; [mono] uses the monospace font; [action] makes it tappable (no underline). */
    private fun SpannableStringBuilder.appendStyled(part: String, color: Int, mono: Boolean = false, action: (() -> Unit)? = null) {
        val start = length
        append(part)
        setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (mono) setSpan(TypefaceSpan("monospace"), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (action != null) {
            setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = action()

                override fun updateDrawState(ds: TextPaint) {
                    ds.color = color
                    ds.isUnderlineText = false
                }
            }, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    companion object {
        /** Puts [text] on the clipboard. Android 13 and later show their own "copied" note, older ones get a toast. */
        fun copy(context: Context, text: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val copied = runCatching { clipboard.setPrimaryClip(ClipData.newPlainText("ip", text)) }.isSuccess
            if (copied && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, R.string.proxy_ip_history_copied, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
