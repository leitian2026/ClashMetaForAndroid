package com.github.kr328.clash.design.custom

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyIpHistoryEntry
import com.github.kr328.clash.common.custom.ProxyIpHomeState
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
    private const val MAX_HOME_KEYS = 3

    /** "当前写入" with one IP per line under each key; the IPs the last write added carry a green "+". */
    fun written(context: Context, ips: Map<String, List<String>>, last: ProxyIpHistoryEntry?, backups: Map<String, String> = emptyMap()): CharSequence {
        val entries = ips.entries.filter { it.value.isNotEmpty() }
        if (entries.isEmpty()) return ""
        val text = SpannableStringBuilder(context.getString(R.string.proxy_ip_written_title))
        appendIps(text, entries.take(MAX_KEYS), ProxyIpHistoryView.addedIps(last), ProxyIpHistoryPalette(context), backups)
        if (entries.size > MAX_KEYS) text.append('\n').append(context.getString(R.string.proxy_ip_written_more, entries.size - MAX_KEYS))
        return text
    }

    /** One key per line (bold), then its IPs, one per line in monospace; a new IP (see [added]) starts with a green "+". */
    private fun appendIps(
        text: SpannableStringBuilder,
        entries: List<Map.Entry<String, List<String>>>,
        added: Map<String, Set<String>>,
        palette: ProxyIpHistoryPalette,
        backups: Map<String, String> = emptyMap(), // CUSTOM #180: key (country in hosts mode, target node in server mode) -> the backup country whose IPs are written for it
    ) {
        entries.forEach { entry ->
            text.append('\n')
            val keyStart = text.length
            text.append(ProxyIpCountryText.keyLabel(entry.key))
            backups[entry.key]?.let { text.append("（暂用备用 ").append(ProxyIpCountryText.label(it)).append("）") }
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
    }

    /**
     * Home card text: the result (red when the run failed), then what the newest write changed ("US +1 −1" in the history's colours,
     * with what started it), then when it was written. A line without content is left out.
     */
    fun homeLines(context: Context, state: ProxyIpHomeState): CharSequence {
        val palette = ProxyIpHistoryPalette(context)
        val text = SpannableStringBuilder()
        fun newLine() { if (text.isNotEmpty()) text.append('\n') }
        if (state.result.isNotBlank()) {
            text.append(ProxyIpCountryText.decorate(state.result))
            if (state.failed) text.setSpan(ForegroundColorSpan(ContextCompat.getColor(context, R.color.custom_notice_red)), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (state.backups.isNotEmpty()) { // CUSTOM #180: shown while a backup country stands in, from the rule's lastBackups
            newLine()
            text.append(state.backups)
        }
        if (state.changes.isNotEmpty()) {
            newLine()
            state.changes.take(MAX_HOME_KEYS).forEachIndexed { index, count ->
                if (index > 0) text.append(" · ")
                text.append(ProxyIpCountryText.keyLabel(count.key))
                if (count.added > 0) text.append(' ').appendColored("+" + count.added, palette.added)
                if (count.removed > 0) text.append(' ').appendColored("−" + count.removed, palette.removed)
            }
            if (state.changes.size > MAX_HOME_KEYS) text.append(" ").append(context.getString(R.string.proxy_ip_written_more, state.changes.size - MAX_HOME_KEYS))
            if (state.trigger.isNotBlank()) text.append(" · ").append(state.trigger)
        }
        if (state.time.isNotBlank()) {
            newLine()
            text.append(state.time)
        }
        return text
    }

    private fun SpannableStringBuilder.appendColored(part: String, color: Int): SpannableStringBuilder {
        val start = length
        append(part)
        setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return this
    }
}
