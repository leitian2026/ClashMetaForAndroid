package com.github.kr328.clash.design.custom.editor

import java.text.Normalizer
import java.util.Locale

// CUSTOM (changes.md #177): name comparison shared by the missing-reference repair and the half-done-rename check.
// No Android classes, so it can be tested on the JVM.
internal object YamlNameMatch {
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .filterNot { Character.isWhitespace(it) || it == '\u00A0' || it == '\u3000' ||
            it == '\u200B' || it == '\u200C' || it == '\u200D' || it == '\uFEFF' }

    /** Returns -1 when the bounded edit distance exceeds the limit. */
    fun editDistance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return -1
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            var rowMin = current[0]
            val from = maxOf(1, i - limit)
            val to = minOf(b.length, i + limit)
            for (j in 1 until from) current[j] = limit + 1
            for (j in from..to) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                rowMin = minOf(rowMin, current[j])
            }
            for (j in to + 1..b.length) current[j] = limit + 1
            if (rowMin > limit) return -1
            previous = current
        }
        return previous[b.length].takeIf { it <= limit } ?: -1
    }

    /**
     * True when two different names look like the same name before and after a rename: equal once case and
     * blanks are ignored, one contains the other (at least two characters and at least half its length), or a
     * small edit distance.
     */
    fun similar(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val short = if (x.length <= y.length) x else y
        val long = if (x.length <= y.length) y else x
        if (short.codePointCount(0, short.length) >= 2 && short.length * 2 >= long.length && long.contains(short)) return true
        if (x.length < 3 || y.length < 3) return false
        return editDistance(x, y, if (x.length <= 5 && y.length <= 5) 1 else 2) >= 0
    }
}
