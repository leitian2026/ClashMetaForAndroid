package com.github.kr328.clash.common.custom

/** Original-text-only rewrites. Offsets are UTF-16 indices into the untouched source string. */
object ProxyIpTextRewrite {
    data class Replacement(val start: Int, val end: Int, val value: String)
    data class HostsTakeover(val text: String, val originalEntry: String)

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

    fun replaceHostsBlock(text: String, marker: String, entries: Map<String, List<String>>): String? =
        replaceHostsBlockAtIndent(text, marker, entries, managedIndent(text, marker) ?: 2)

    fun takeOverHostsEntry(
        text: String,
        marker: String,
        key: ProxyHostsKeyScanner.Key,
        entries: Map<String, List<String>>,
    ): HostsTakeover? {
        if (marker.isBlank() || marker.any { it == '\n' || it == '\r' } || !key.supported || key.managed) return null
        val current = ProxyHostsKeyScanner.scan(text).keys.firstOrNull {
            it.name == key.name && it.start == key.start && it.end == key.end && it.supported && !it.managed
        } ?: return null
        val nl = if ("\r\n" in text) "\r\n" else "\n"
        val block = hostsBlock(marker, entries, nl, current.indent)
        val replaced = text.substring(current.start, current.end)
        val replacement = appendRangeLineEnding(block, replaced)
        val updated = text.substring(0, current.start) + replacement + text.substring(current.end)
        return HostsTakeover(updated, current.originalEntry)
    }

    /**
     * #180: deletes every BEGIN / END line of [marker]. What stood between them stays as ordinary entries, line endings
     * and all other text are untouched. Used when the markers are not one proper pair, so the next write starts clean.
     */
    fun removeMarkerLines(text: String, marker: String): String {
        if (marker.isBlank() || marker.any { it == '\n' || it == '\r' }) return text
        val begin = "# BEGIN CUSTOM_IP_SOURCE:$marker"
        val end = "# END CUSTOM_IP_SOURCE:$marker"
        val out = StringBuilder(text.length)
        var copied = 0
        for (line in lines(text)) {
            val content = line.content.trim()
            if (content != begin && content != end) continue
            out.append(text, copied, line.start)
            copied = line.next
        }
        out.append(text, copied, text.length)
        return out.toString()
    }

    /** #180: [text] without any country-IP BEGIN / END line, whatever rule it belongs to. */
    fun removeAllMarkerLines(text: String): String {
        if ("CUSTOM_IP_SOURCE:" !in text) return text
        val prefixes = listOf("# BEGIN CUSTOM_IP_SOURCE:", "# END CUSTOM_IP_SOURCE:")
        val out = StringBuilder(text.length)
        var copied = 0
        for (line in lines(text)) {
            val content = line.content.trim()
            if (prefixes.none(content::startsWith)) continue
            out.append(text, copied, line.start)
            copied = line.next
        }
        out.append(text, copied, text.length)
        return out.toString()
    }

    /** Restores the original hosts entry at the managed block position, or removes an inserted block. */
    fun restoreHostsBlock(text: String, marker: String, originalEntry: String): String? {
        if (marker.isBlank() || marker.any { it == '\n' || it == '\r' }) return null
        val lines = lines(text)
        val begin = lines.indexOfFirst { it.content.trim() == "# BEGIN CUSTOM_IP_SOURCE:$marker" }
        if (begin < 0) return null
        val end = (begin + 1 until lines.size).firstOrNull {
            lines[it].content.trim() == "# END CUSTOM_IP_SOURCE:$marker"
        } ?: return null
        val startOffset = lines[begin].start
        val endOffset = lines[end].next
        return text.substring(0, startOffset) + originalEntry + text.substring(endOffset)
    }

    private fun replaceHostsBlockAtIndent(
        text: String,
        marker: String,
        entries: Map<String, List<String>>,
        indent: Int,
    ): String? {
        if (marker.isBlank() || marker.any { it == '\n' || it == '\r' }) return null
        val nl = if ("\r\n" in text) "\r\n" else "\n"
        val begin = "# BEGIN CUSTOM_IP_SOURCE:$marker"
        val end = "# END CUSTOM_IP_SOURCE:$marker"
        val block = hostsBlock(marker, entries, nl, indent)
        val lines = lines(text)
        val beginIndex = lines.indexOfFirst { it.content.trim() == begin }
        if (beginIndex >= 0) {
            val endIndex = (beginIndex + 1 until lines.size).firstOrNull { lines[it].content.trim() == end } ?: return null
            val rangeStart = lines[beginIndex].start
            val rangeEnd = lines[endIndex].next
            val replaced = text.substring(rangeStart, rangeEnd)
            val replacement = appendRangeLineEnding(block, replaced)
            return text.substring(0, rangeStart) + replacement + text.substring(rangeEnd)
        }
        val hostsIndex = lines.indexOfFirst { rootKey(it.content, "hosts") }
        if (hostsIndex < 0) {
            val prefix = if (text.isEmpty() || text.endsWith("\n") || text.endsWith("\r")) "" else nl
            return text + prefix + "hosts:" + nl + block + nl
        }
        val hostsLine = lines[hostsIndex]
        val inline = hostsLine.content.substringAfter("hosts:", "").trim()
        if (inline.isNotEmpty() && !inline.startsWith("#")) return null
        val insertAt = hostsLine.next
        val prefix = if (insertAt == hostsLine.start + hostsLine.content.length) nl else ""
        val suffix = if (insertAt < text.length) nl else ""
        return text.substring(0, insertAt) + prefix + block + suffix + text.substring(insertAt)
    }

    private fun appendRangeLineEnding(block: String, replaced: String): String = when {
        replaced.endsWith("\r\n") -> block + "\r\n"
        replaced.endsWith("\n") -> block + "\n"
        replaced.endsWith("\r") -> block + "\r"
        else -> block
    }

    private fun hostsBlock(
        marker: String,
        entries: Map<String, List<String>>,
        nl: String,
        indent: Int,
    ): String {
        val pad = " ".repeat(indent)
        return buildString {
            append("# BEGIN CUSTOM_IP_SOURCE:").append(marker).append(nl)
            entries.forEach { (domain, ips) ->
                if (domain.isBlank() || ips.isEmpty()) return@forEach
                append(pad).append(quoteKey(domain)).append(':').append(nl)
                ips.forEach { ip ->
                    append(pad).append("  - ").append(ip).append(nl)
                }
            }
            append("# END CUSTOM_IP_SOURCE:").append(marker)
        }
    }

    private fun managedIndent(text: String, marker: String): Int? {
        val lines = lines(text)
        val begin = lines.indexOfFirst { it.content.trim() == "# BEGIN CUSTOM_IP_SOURCE:$marker" }
        if (begin < 0) return null
        return lines.drop(begin + 1).firstNotNullOfOrNull { line ->
            val value = line.content
            if (value.isBlank() || value.trimStart().startsWith("#")) null
            else value.indexOfFirst { it != ' ' }.takeIf { it >= 0 }
        }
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
