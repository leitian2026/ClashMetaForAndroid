package com.github.kr328.clash.design.custom

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import com.github.kr328.clash.common.custom.ProxyIpHistoryEntry
import com.github.kr328.clash.common.custom.ProxyIpHistoryView
import com.github.kr328.clash.design.R

/** CUSTOM #180: colours of the "+" / "−" IP marks and of the trigger tags, for the light and the dark theme. */
internal class ProxyIpHistoryPalette(context: Context) {
    private val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun pick(light: Long, dark: Long): Int = (if (night) dark else light).toInt()

    val added = pick(0xFF2E7D32, 0xFF81C784)
    val removed = pick(0xFFC62828, 0xFFE57373)
    val kept = Color.GRAY

    /** Tag colour by what started the write (trigger texts are stored as Chinese words). */
    fun trigger(trigger: String): Int = when {
        trigger.contains("手动") -> pick(0xFF1E88E5, 0xFF64B5F6)
        trigger.contains("订阅") -> pick(0xFF00897B, 0xFF4DB6AC)
        trigger.contains("切换") -> pick(0xFFEF6C00, 0xFFFFB74D)
        trigger.contains("补应用") -> pick(0xFF7E57C2, 0xFFB39DDB)
        else -> kept
    }
}

/** CUSTOM #180: styled texts of the rule page that share the history page's look (monospace IPs, "+" for new ones). */
internal object ProxyIpHistoryStyle {
    private const val MAX_KEYS = 8

    /** "当前写入" with one IP per line under each key; the IPs the last write added carry a green "+". */
    fun written(context: Context, ips: Map<String, List<String>>, last: ProxyIpHistoryEntry?): CharSequence {
        val entries = ips.entries.filter { it.value.isNotEmpty() }
        if (entries.isEmpty()) return ""
        val palette = ProxyIpHistoryPalette(context)
        val added = ProxyIpHistoryView.addedIps(last)
        val text = SpannableStringBuilder(context.getString(R.string.proxy_ip_written_title))
        entries.take(MAX_KEYS).forEach { entry ->
            text.append('\n')
            val keyStart = text.length
            text.append(entry.key)
            text.setSpan(StyleSpan(Typeface.BOLD), keyStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ProxyIpHistoryView.sortIps(entry.value).forEach { ip ->
                text.append('\n')
                val isNew = ip in added[entry.key].orEmpty()
                val start = text.length
                text.append(if (isNew) "+ " else "  ").append(ip)
                text.setSpan(TypefaceSpan("monospace"), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (isNew) text.setSpan(ForegroundColorSpan(palette.added), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (entries.size > MAX_KEYS) text.append('\n').append(context.getString(R.string.proxy_ip_written_more, entries.size - MAX_KEYS))
        return text
    }

    /** A node row: its last line ("当前写入：…") in the monospace font, the IPs lined up like on the history page. */
    fun nodeRow(text: String): CharSequence {
        val cut = text.lastIndexOf("\n当前写入：")
        if (cut < 0) return text
        return SpannableStringBuilder(text).apply {
            setSpan(TypefaceSpan("monospace"), cut + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
