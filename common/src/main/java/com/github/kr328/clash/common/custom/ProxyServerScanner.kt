package com.github.kr328.clash.common.custom

/** Small single-pass scanner for root proxies: entries; offsets address the original UTF-16 string. */
object ProxyServerScanner {
    const val MAX_LINE = 4000
    data class Node(val name: String, val server: String, val serverStart: Int, val serverEnd: Int, val line: Int, val port: String?, val portStart: Int, val portEnd: Int, val portKeyCount: Int = if (port == null) 0 else 1, val portInsertStart: Int = -1, val portInsertPrefix: String = "", val portInsertSuffix: String = "")
    data class Unreadable(val line: Int, val reason: String)
    data class Result(val nodes: List<Node>, val unreadable: List<Unreadable>, val hasProxiesSection: Boolean)
    private data class Line(val number: Int, val start: Int, val value: String, val end: Int, val next: Int, val newline: String)
    private data class Scalar(val value: String, val start: Int, val end: Int)
    private data class Block(var line: Int, var indent: Int, var name: String? = null, var server: Scalar? = null, var port: Scalar? = null, var portKeyCount: Int = 0, var lastFieldInsertStart: Int = -1, var portInsertPrefix: String = "", var portInsertSuffix: String = "", var insertError: String? = null, var error: String? = null)

    fun scan(text: String): Result {
        val nodes = ArrayList<Node>()
        val unreadable = ArrayList<Unreadable>()
        var active = false
        var current: Block? = null
        var skipFlow = false

        fun finish() {
            val item = current ?: return
            current = null
            val name = item.name
            val server = item.server
            val reason = item.error ?: when {
                name.isNullOrBlank() -> "missing name"
                server == null -> "missing server"
                else -> null
            }
            if (reason != null) unreadable += Unreadable(item.line, reason)
            else nodes += Node(name!!, server!!.value, server.start, server.end, item.line, item.port?.value, item.port?.start ?: -1, item.port?.end ?: -1, item.portKeyCount, if (item.insertError == null) item.lastFieldInsertStart else -1, item.portInsertPrefix, item.portInsertSuffix)
        }

        for (line in lines(text)) {
            val raw = line.value
            val bom = if (line.start == 0 && raw.startsWith('\uFEFF')) 1 else 0
            val value = raw.substring(bom)
            val trimmed = value.trim()
            if (!active) {
                if (indent(value) == 0 && isKey(value, "proxies")) active = true
                continue
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val pad = indent(value)
            if (pad == 0) {
                finish()
                break
            }
            if (raw.length > MAX_LINE) {
                if (sequence(trimmed)) {
                    finish()
                    unreadable += Unreadable(line.number, "line exceeds $MAX_LINE characters")
                    skipFlow = trimmed.startsWith("- {")
                } else if (current != null) current!!.error = "line exceeds $MAX_LINE characters"
                else unreadable += Unreadable(line.number, "line exceeds $MAX_LINE characters")
                continue
            }
            if (skipFlow) {
                if (sequence(trimmed)) skipFlow = false else continue
            }
            val absolute = line.start + bom
            if (sequence(trimmed)) {
                finish()
                val item = trimmed.substring(1).trimStart()
                val offset = value.indexOf(trimmed) + 1 + (trimmed.substring(1).length - item.length)
                val itemStart = absolute + offset
                if (item.startsWith("{")) {
                    val parsed = flow(item, itemStart, line.number)
                    if (parsed.first != null) nodes += parsed.first!!
                    else {
                        unreadable += Unreadable(line.number, parsed.second ?: "unsupported flow node")
                        if (flowClose(item) < 0) skipFlow = true
                    }
                } else {
                    val block = Block(line.number, pad)
                    current = block
                    val field = keyValue(item, itemStart)
                    if (field != null) {
                        setBlockInsertion(block, line)
                        if (field.first == "name") block.name = field.second?.value
                        if (field.first == "server") block.server = field.second
                        if (field.first == "server" && field.second == null) block.error = "empty server"
                        if (field.first == "port") {
                            block.portKeyCount++
                            block.port = if (block.portKeyCount == 1) field.second else null
                        }
                    } else block.insertError = "unsupported node field syntax"
                }
                continue
            }
            val block = current ?: continue
            if (pad <= block.indent) {
                finish()
                continue
            }
            setBlockInsertion(block, line)
            if (pad != block.indent + 2) continue
            val fieldOffset = absolute + value.indexOfFirst { !it.isWhitespace() }
            val field = keyValue(value.trimStart(), fieldOffset)
            if (field == null) {
                block.insertError = "unsupported node field syntax"
                continue
            }
            when (field.first) {
                "name" -> if (block.name != null) block.error = "duplicate name" else block.name = field.second?.value
                "server" -> if (block.server != null) block.error = "duplicate server" else {
                    block.server = field.second
                    if (field.second == null) block.error = "empty server"
                }
                "port" -> {
                    block.portKeyCount++
                    block.port = if (block.portKeyCount == 1) field.second else null
                }
            }
        }
        finish()
        return Result(nodes, unreadable.distinctBy { it.line to it.reason }, active)
    }

    private fun lines(text: String): List<Line> {
        val result = ArrayList<Line>()
        var start = 0
        var number = 1
        while (start < text.length) {
            var end = start
            while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
            var next = end
            if (next < text.length) next += if (text[next] == '\r' && next + 1 < text.length && text[next + 1] == '\n') 2 else 1
            result += Line(number++, start, text.substring(start, end), end, next, text.substring(end, next))
            start = next
        }
        return result
    }

    private fun setBlockInsertion(block: Block, line: Line) {
        block.lastFieldInsertStart = line.next
        val fieldIndent = " ".repeat(block.indent + 2)
        if (line.newline.isEmpty()) {
            block.portInsertPrefix = "\n$fieldIndent" + "port: "
            block.portInsertSuffix = ""
        } else {
            block.portInsertPrefix = "$fieldIndent" + "port: "
            block.portInsertSuffix = line.newline
        }
    }

    private fun indent(value: String): Int = value.indexOfFirst { it != ' ' }.let { if (it < 0) value.length else it }
    private fun sequence(value: String): Boolean = value == "-" || value.startsWith("- ")

    private fun isKey(value: String, key: String): Boolean {
        if (value.isNotEmpty() && value[0].isWhitespace()) return false
        val clean = stripComment(value.trim())
        return clean == "$key:" || clean.startsWith("$key: ")
    }

    private fun keyValue(value: String, absolute: Int): Pair<String, Scalar?>? {
        var quote: Char? = null
        var escaped = false
        var colon = -1
        for (i in value.indices) {
            val c = value[i]
            if (quote != null) {
                if (quote == '"' && c == '\\' && !escaped) { escaped = true; continue }
                if (c == quote && !escaped) quote = null
                escaped = false
            } else if (c == '"' || c == '\'') quote = c
            else if (c == ':') { colon = i; break }
        }
        if (colon <= 0) return null
        val key = value.substring(0, colon).trim()
        if (key.isEmpty() || key.any { it.isWhitespace() }) return null
        return key to scalar(value, colon + 1, absolute)
    }

    private fun scalar(value: String, from: Int, absolute: Int): Scalar? {
        var start = from
        while (start < value.length && value[start].isWhitespace()) start++
        if (start >= value.length) return null
        var quote: Char? = null
        var escaped = false
        var end = value.length
        for (i in start until value.length) {
            val c = value[i]
            if (quote != null) {
                if (quote == '"' && c == '\\' && !escaped) { escaped = true; continue }
                if (c == quote && !escaped) quote = null
                escaped = false
            } else if (c == '"' || c == '\'') quote = c
            else if (c == '#' && (i == start || value[i - 1].isWhitespace())) { end = i; break }
        }
        while (end > start && value[end - 1].isWhitespace()) end--
        if (end <= start) return null
        val q = value[start]
        if (q == '"' || q == '\'') {
            if (end - start < 2 || value[end - 1] != q) return null
            val inner = value.substring(start + 1, end - 1)
            val decoded = if (q == '"') inner.replace("\\\"", "\"").replace("\\\\", "\\") else inner.replace("''", "'")
            return Scalar(decoded, absolute + start + 1, absolute + end - 1)
        }
        if (quote != null) return null
        val raw = value.substring(start, end)
        if (raw.startsWith("[") || raw.startsWith("{") || raw.startsWith("&") || raw.startsWith("*")) return null
        return Scalar(raw, absolute + start, absolute + end)
    }

    private fun flow(value: String, absolute: Int, line: Int): Pair<Node?, String?> {
        val close = flowClose(value)
        if (close < 0) return null to "multi-line flow node is unsupported"
        if (stripComment(value.substring(close + 1)).isNotBlank()) return null to "trailing flow content is unsupported"
        var name: String? = null
        var server: Scalar? = null
        var port: Scalar? = null
        var portKeyCount = 0
        var start = 1
        var quote: Char? = null
        var escaped = false
        var nested = 0
        for (i in 1..close) {
            val c = if (i < close) value[i] else ','
            if (quote != null) {
                if (quote == '"' && c == '\\' && !escaped) { escaped = true; continue }
                if (c == quote && !escaped) quote = null
                escaped = false
            } else when (c) {
                '"', '\'' -> quote = c
                '{', '[' -> nested++
                '}', ']' -> if (nested > 0) nested--
                ',' -> if (nested == 0) {
                    val field = keyValue(value.substring(start, i), absolute + start)
                    if (field?.first == "name") name = field.second?.value
                    if (field?.first == "server") server = field.second
                    if (field?.first == "port") {
                        portKeyCount++
                        port = if (portKeyCount == 1) field.second else null
                    }
                    start = i + 1
                }
            }
        }
        if (name.isNullOrBlank()) return null to "missing name"
        if (server == null) return null to "missing server"
        var insertAt = close
        while (insertAt > 1 && value[insertAt - 1].isWhitespace()) insertAt--
        val prefix = if (insertAt > 1 && value[insertAt - 1] == ',') " port: " else ", port: "
        if (prefix == " port: ") insertAt++
        val suffix = value.substring(insertAt, close)
        return Node(name!!, server!!.value, server!!.start, server!!.end, line, port?.value, port?.start ?: -1, port?.end ?: -1, portKeyCount, absolute + insertAt, prefix, suffix) to null
    }

    private fun flowClose(value: String): Int {
        var quote: Char? = null
        var escaped = false
        var depth = 0
        for (i in value.indices) {
            val c = value[i]
            if (quote != null) {
                if (quote == '"' && c == '\\' && !escaped) { escaped = true; continue }
                if (c == quote && !escaped) quote = null
                escaped = false
            } else when (c) {
                '"', '\'' -> quote = c
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
        }
        return -1
    }

    private fun stripComment(value: String): String {
        var quote: Char? = null
        var escaped = false
        for (i in value.indices) {
            val c = value[i]
            if (quote != null) {
                if (quote == '"' && c == '\\' && !escaped) { escaped = true; continue }
                if (c == quote && !escaped) quote = null
                escaped = false
            } else if (c == '"' || c == '\'') quote = c
            else if (c == '#' && (i == 0 || value[i - 1].isWhitespace())) return value.substring(0, i)
        }
        return value
    }
}
