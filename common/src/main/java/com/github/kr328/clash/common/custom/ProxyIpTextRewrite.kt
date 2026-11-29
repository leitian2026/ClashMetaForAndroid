package com.github.kr328.clash.common.custom

/** Original-text-only rewrites. Offsets are UTF-16 indices into the untouched source string. */
object ProxyIpTextRewrite {
    data class Replacement(val start: Int, val end: Int, val value: String)

    fun replaceServerValues(text: String, replacements: List<Replacement>): String? {
        if (replacements.isEmpty()) return text
        val ordered = replacements.sortedByDescending { it.start }
        val output = StringBuilder(text)
        var previousStart = text.length + 1
        for (item in ordered) {
            if (item.start < 0 || item.end < item.start || item.end > text.length || item.end > previousStart) return null
            output.replace(item.start, item.end, item.value)
            previousStart = item.start
        }
        return output.toString()
    }

    fun replaceHostsBlock(text: String, marker: String, entries: Map<String, List<String>>): String? {
        if (marker.isBlank() || marker.any { it == '\n' || it == '\r' }) return null
        val nl = if ("\r\n" in text) "\r\n" else "\n"
        val begin = "# BEGIN CUSTOM_IP_SOURCE:$marker"
        val end = "# END CUSTOM_IP_SOURCE:$marker"
        val block = buildString {
            append(begin).append(nl)
            entries.forEach { (domain, ips) ->
                if (domain.isBlank() || ips.isEmpty()) return@forEach
                append("  ").append(quoteKey(domain)).append(':').append(nl)
                append("    - ").append(ips.joinToString(", ")).append(nl)
            }
            append(end)
        }
        val lines = lines(text)
        val beginIndex = lines.indexOfFirst { it.content.trim() == begin }
        if (beginIndex >= 0) {
            val endIndex = (beginIndex + 1 until lines.size).firstOrNull { lines[it].content.trim() == end } ?: return null
            return text.substring(0, lines[beginIndex].start) + block + text.substring(lines[endIndex].next)
        }
        val hostsIndex = lines.indexOfFirst { rootKey(it.content, "hosts") }
        if (hostsIndex < 0) {
            val prefix = if (text.isEmpty() || text.endsWith("\n") || text.endsWith("\r")) "" else nl
            return text + prefix + "hosts:" + nl + block + nl
        }
        val hostsLine = lines[hostsIndex]
        val inline = hostsLine.content.substringAfter("hosts:", "").trim()
        if (inline.isNotEmpty() && !inline.startsWith("#")) return null
        val sectionEnd = (hostsIndex + 1 until lines.size).firstOrNull {
            val line = lines[it].content
            line.isNotBlank() && !line.trimStart().startsWith("#") && line.firstOrNull()?.let { c -> c != ' ' && c != '\t' } == true
        } ?: lines.size
        val insertAt = if (sectionEnd < lines.size) lines[sectionEnd].start else text.length
        val prefix = if (insertAt > 0 && text[insertAt - 1] != '\n' && text[insertAt - 1] != '\r') nl else ""
        val suffix = if (insertAt < text.length) nl else if (text.endsWith("\n") || text.endsWith("\r")) "" else nl
        return text.substring(0, insertAt) + prefix + block + suffix + text.substring(insertAt)
    }

    private data class Line(val start: Int, val next: Int, val content: String)

    private fun lines(text: String): List<Line> {
        val result = ArrayList<Line>()
        var start = 0
        while (start < text.length) {
            var end = start
            while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
            var next = end
            if (next < text.length) next += if (text[next] == '\r' && next + 1 < text.length && text[next + 1] == '\n') 2 else 1
            result += Line(start, next, text.substring(start, end))
            start = next
        }
        return result
    }

    private fun rootKey(line: String, key: String): Boolean {
        val value = line.removePrefix("\uFEFF")
        if (value.isEmpty() || value[0].isWhitespace() || value.trimStart().startsWith("#")) return false
        val clean = value.substringBefore('#').trimEnd()
        return clean == "$key:" || clean.startsWith("$key: ")
    }

    private fun quoteKey(value: String): String {
        val needsQuote = value.any { it.isWhitespace() || it in ":#[]{}," }
        if (!needsQuote) return value
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
