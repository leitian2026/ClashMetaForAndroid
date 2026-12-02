package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyServerScanner
import java.io.File

/**
 * #180: scan results of a config file, reused while the file's modified time and length are unchanged
 * (same content gives the same result, so this cache has no time limit). No Android dependency.
 */
class ProxyIpScanCache(private val maxEntries: Int = 8) {
    class Indexed(val scan: ProxyServerScanner.Result) {
        /** Country match of every scanned node, same order as [ProxyServerScanner.Result.nodes]; computed once on demand. */
        val matches: List<ProxyCountryMatcher.Match> by lazy { scan.nodes.map { ProxyCountryMatcher.match(it.name) } }
    }

    private class Entry(val modified: Long, val length: Long, val indexed: Indexed)

    private val entries = HashMap<String, Entry>()

    /** Cached scan of [file], or a fresh scan of the text from [readText]; null when the text cannot be read. */
    @Synchronized
    fun get(file: File, readText: (File) -> String?): Indexed? {
        val modified = file.lastModified()
        val length = file.length()
        val cached = entries[file.path]
        if (cached != null && cached.modified == modified && cached.length == length) return cached.indexed
        val text = readText(file) ?: return null
        val indexed = Indexed(ProxyServerScanner.scan(text))
        // Cache only when the file did not change while it was being read.
        if (file.lastModified() == modified && file.length() == length) {
            if (entries.size >= maxEntries && file.path !in entries) entries.clear()
            entries[file.path] = Entry(modified, length, indexed)
        } else {
            entries.remove(file.path)
        }
        return indexed
    }

    /**
     * Scan of [text], the content that a subscription update just committed to [file]. An unchanged cached scan is
     * reused; otherwise [text] is scanned and kept for the file's current stamp, but only when the file still holds
     * exactly [text], so later selection events reuse it instead of parsing the file again.
     */
    @Synchronized
    fun getForText(file: File, text: String, readText: (File) -> String?): Indexed {
        val modified = file.lastModified()
        val length = file.length()
        val cached = entries[file.path]
        if (cached != null && cached.modified == modified && cached.length == length) return cached.indexed
        val indexed = Indexed(ProxyServerScanner.scan(text))
        if (file.lastModified() == modified && file.length() == length && readText(file) == text) {
            if (entries.size >= maxEntries && file.path !in entries) entries.clear()
            entries[file.path] = Entry(modified, length, indexed)
        }
        return indexed
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
