package com.github.kr328.clash.service.custom

/**
 * #180: text form of the saved resolve cache (one line per source and per domain). Pure text in, pure text out; the
 * file itself is handled by [ProxyIpResolvePersist]. A damaged line is skipped, a wrong header means nothing is restored.
 */
internal object ProxyIpResolveSnapshot {
    private const val HEADER = "ipresolve1"

    fun encode(saved: List<ProxyIpResolveCache.Saved>): String = buildString {
        append(HEADER).append('\n')
        saved.forEach { source ->
            append("S\t").append(source.sourceKey).append('\t').append(source.modified).append('\t').append(source.length)
                .append('\t').append(source.fingerprint).append('\t').append(source.createdAt).append('\n')
            source.ips.forEach { (domain, ips) ->
                if (ips.isNotEmpty()) append("D\t").append(domain).append('\t').append(ips.joinToString(",")).append('\n')
            }
        }
    }

    fun decode(text: String): List<ProxyIpResolveCache.Saved> {
        val lines = text.lines()
        if (lines.firstOrNull() != HEADER) return emptyList()
        val result = ArrayList<ProxyIpResolveCache.Saved>()
        var key = ""
        var modified = 0L
        var length = 0L
        var fingerprint = ""
        var createdAt = 0L
        var ips = LinkedHashMap<String, List<String>>()
        var isOpen = false
        fun flush() {
            if (isOpen) result += ProxyIpResolveCache.Saved(key, modified, length, fingerprint, createdAt, ips)
            isOpen = false
            ips = LinkedHashMap()
        }
        lines.drop(1).forEach { line ->
            val parts = line.split('\t')
            when {
                parts[0] == "S" && parts.size == 6 -> {
                    flush()
                    val m = parts[2].toLongOrNull()
                    val l = parts[3].toLongOrNull()
                    val c = parts[5].toLongOrNull()
                    if (parts[1].isNotEmpty() && m != null && l != null && c != null) {
                        key = parts[1]
                        modified = m
                        length = l
                        fingerprint = parts[4]
                        createdAt = c
                        isOpen = true
                    }
                }
                parts[0] == "D" && parts.size == 3 && isOpen && parts[1].isNotEmpty() -> {
                    val values = parts[2].split(',').filter { it.isNotEmpty() }
                    if (values.isNotEmpty()) ips[parts[1]] = values
                }
            }
        }
        flush()
        return result
    }
}
