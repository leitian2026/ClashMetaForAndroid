package com.github.kr328.clash.common.custom

/** Scans root-level hosts keys without parsing the same proxies section twice. */
object ProxyHostsKeyScanner {
    data class Key(
        val name: String,
        val startLine: Int,
        val endLine: Int,
        val start: Int,
        val end: Int,
        val indent: Int,
        val originalEntry: String,
        val supported: Boolean,
        val managed: Boolean,
    )

    data class Result(
        val keys: List<Key>,
        val hasHostsSection: Boolean,
        val supported: Boolean,
    )

    private data class Line(val number: Int, val start: Int, val next: Int, val text: String)

    fun scan(text: String): Result {
        val lines = lines(text)
        if (lines.any { it.text.removePrefix("\uFEFF").let { value ->
                value == "---" || value == "..."
            } }) return Result(emptyList(), false, false)
        val hostsIndex = lines.indexOfFirst { rootKey(it.text, "hosts") }
        if (hostsIndex < 0) return Result(emptyList(), false, true)
        val header = lines[hostsIndex]
        val inline = header.text.substringAfter("hosts:", "").substringBeforeComment().trim()
        if (inline.isNotEmpty()) return Result(emptyList(), true, false)

        val keys = ArrayList<Key>()
        var index = hostsIndex + 1
        var managed = false
        while (index < lines.size) {
            val line = lines[index]
            val raw = line.text
            val comment = raw.trim()
            if (comment.startsWith("# BEGIN CUSTOM_IP_SOURCE:")) {
                managed = true
                index++
                continue
            }
            if (comment.startsWith("# END CUSTOM_IP_SOURCE:")) {
                managed = false
                index++
                continue
            }
            if (raw.isBlank() || raw.trimStart().startsWith("#")) {
                index++
                continue
            }
            val indent = indentation(raw)
            if (indent == 0) break
            val parsed = parseKey(raw.trimStart())
            if (parsed == null) {
                index++
                continue
            }
            val startIndex = index
            var endIndex = index + 1
            while (endIndex < lines.size) {
                val next = lines[endIndex].text
                val marker = next.trim()
                if (marker.startsWith("# BEGIN CUSTOM_IP_SOURCE:") ||
                    marker.startsWith("# END CUSTOM_IP_SOURCE:")
                ) break
                if (next.isNotBlank() && !next.trimStart().startsWith("#")) {
                    val nextIndent = indentation(next)
                    if (nextIndent < indent ||
                        (nextIndent == indent && parseKey(next.trimStart()) != null) ||
                        (nextIndent == indent && !next.trimStart().startsWith("-"))
                    ) break
                }
                endIndex++
            }
            val lastContentIndex = (index until endIndex).lastOrNull { candidate ->
                val value = lines[candidate].text
                value.isNotBlank() && !value.trimStart().startsWith("#")
            } ?: index
            val entryEnd = lines[lastContentIndex].next
            val original = text.substring(line.start, entryEnd)
            val value = parsed.second
            val inlineList = value.startsWith("[") && isSupportedInlineList(value)
            val unsupported = value.startsWith("{") ||
                (value.startsWith("[") && !inlineList) ||
                containsAnchorOrAlias(original) || parsed.first.isBlank()
            keys += Key(
                name = unquoteKey(parsed.first),
                startLine = line.number,
                endLine = lines[lastContentIndex].number,
                start = line.start,
                end = entryEnd,
                indent = indent,
                originalEntry = original,
                supported = !unsupported,
                managed = managed,
            )
            index = endIndex
        }
        return Result(keys, true, keys.all { it.supported })
    }

    /** Returns duplicate hosts key names, including keys whose value format is unsupported. */
    fun duplicateKeyNames(result: Result): Set<String> =
        result.keys.groupingBy { it.name }.eachCount()
            .filterValues { it > 1 }
            .keys

    /** Uses ProxyServerScanner's offsets and node parsing; only filters literal IP addresses here. */
    fun nonIpServerValues(text: String): List<ProxyServerScanner.Node> =
        nonIpServerValues(ProxyServerScanner.scan(text))

    fun nonIpServerValues(scan: ProxyServerScanner.Result): List<ProxyServerScanner.Node> =
        scan.nodes.filterNot { isIpAddress(it.server) }

    private fun isIpAddress(value: String): Boolean {
        val host = value.removePrefix("[").removeSuffix("]")
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { part ->
                part.isNotEmpty() && part.all(Char::isDigit) && part.toIntOrNull()?.let { it in 0..255 } == true
            }
        ) return true
        if (':' !in host || host.count { it == ':' } < 2) return false
        return host.all { it == ':' || it == '.' || it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun containsAnchorOrAlias(value: String): Boolean =
        Regex("(^|\\s)[&*][A-Za-z0-9_-]+").containsMatchIn(value)

    private fun isSupportedInlineList(value: String): Boolean =
        value.endsWith("]") &&
            value.count { it == '[' } == 1 &&
            value.count { it == ']' } == 1 &&
            !containsAnchorOrAlias(value)

    private fun parseKey(value: String): Pair<String, String>? {
        var quote: Char? = null
        var escaped = false
        for (index in value.indices) {
            val char = value[index]
            if (quote != null) {
                if (quote == '"' && char == '\\' && !escaped) {
                    escaped = true
                    continue
                }
                if (char == quote && !escaped) quote = null
                escaped = false
            } else if (char == '"' || char == '\'') {
                quote = char
            } else if (char == ':') {
                val key = value.substring(0, index).trim()
                if (key.isEmpty()) return null
                return key to value.substring(index + 1).substringBeforeComment().trim()
            }
        }
        return null
    }

    private fun unquoteKey(value: String): String = when {
        value.length >= 2 && value.first() == '"' && value.last() == '"' ->
            value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        value.length >= 2 && value.first() == '\'' && value.last() == '\'' ->
            value.substring(1, value.length - 1).replace("''", "'")
        else -> value
    }

    private fun rootKey(value: String, key: String): Boolean {
        val clean = value.removePrefix("\uFEFF")
        if (clean.isEmpty() || clean[0].isWhitespace() || clean.trimStart().startsWith("#")) return false
        val content = clean.substringBeforeComment().trimEnd()
        return content == "$key:" || content.startsWith("$key: ")
    }

    private fun String.substringBeforeComment(): String {
        var quote: Char? = null
        var escaped = false
        for (index in indices) {
            val char = this[index]
            if (quote != null) {
                if (quote == '"' && char == '\\' && !escaped) {
                    escaped = true
                    continue
                }
                if (char == quote && !escaped) quote = null
                escaped = false
            } else if (char == '"' || char == '\'') quote = char
            else if (char == '#' && (index == 0 || this[index - 1].isWhitespace())) return substring(0, index)
        }
        return this
    }

    private fun indentation(value: String): Int =
        value.indexOfFirst { it != ' ' }.let { if (it < 0) value.length else it }

    private fun lines(text: String): List<Line> {
        val result = ArrayList<Line>()
        var start = 0
        var number = 1
        while (start < text.length) {
            var end = start
            while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
            var next = end
            if (next < text.length) next += if (text[next] == '\r' && next + 1 < text.length && text[next + 1] == '\n') 2 else 1
            result += Line(number++, start, next, text.substring(start, end))
            start = next
        }
        return result
    }
}
