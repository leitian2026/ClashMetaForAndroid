package com.github.kr328.clash.common.custom

import java.io.File

// CUSTOM (changes.md #35): pure helpers for the home-page issues card, so that it re-reads / re-parses / redraws
// only when an input really changed. No Android classes here (unit-tested in tests/custom/StampedCacheTests.kt).

/** Change marker of a file: name, modified time and length. A missing file has its own stable marker. */
object FileStamp {
    fun of(file: File): String =
        if (file.isFile) file.name + ":" + file.lastModified() + ":" + file.length() else file.name + ":-"

    /** Marker of several files; the order of [files] does not matter, an empty list gives "". */
    fun ofAll(files: Collection<File>): String =
        files.sortedBy { it.name }.joinToString("|") { of(it) }
}

/**
 * Keeps the last loaded value together with the stamp it was loaded for. The stamp must be computed BEFORE
 * [get] loads, so a file that changes in between is simply loaded again next time (never stale for good).
 * A loader that throws stores nothing. A null value is a valid cached value.
 * Not thread-safe: one caller at a time (the home page refreshes from a single coroutine).
 */
class StampedValue<T> {
    private var has = false
    private var stamp = ""
    private var value: T? = null

    fun get(newStamp: String, load: () -> T): T {
        if (has && stamp == newStamp) {
            @Suppress("UNCHECKED_CAST")
            return value as T
        }
        val loaded = load()
        stamp = newStamp
        value = loaded
        has = true
        return loaded
    }
}

/** Remembers the key of what was last drawn; [needsRender] is false only for an identical key that was drawn. */
class RenderGate<K> {
    private var has = false
    private var last: K? = null

    fun needsRender(key: K): Boolean = !has || last != key

    /** Call only after the drawing really happened. */
    fun rendered(key: K) {
        last = key
        has = true
    }
}

/** Everything the home-page issues card is built from. Equal keys give an identical card. */
data class IssuesInputKey(
    val running: Boolean,
    val raw: String?,
    val readFailed: String?,
    val identityStamp: String,
    val ruleStamp: String,
    val switchStamp: String,
    val guardStamp: String,
    /** Drawn text of the country-IP line; its "how long ago" part changes with time, not with any file. */
    val proxyIpStatus: String? = null,
)
