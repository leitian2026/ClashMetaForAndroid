package com.github.kr328.clash.common.custom

import java.text.Normalizer
import java.util.Locale

/** Generic country extraction for proxy names: flags, ISO codes, aliases and localized country names. */
object ProxyCountryMatcher {
    data class Match(
        val countryCode: String?,
        val flagCountryCode: String?,
        val textCountryCode: String?,
        val mismatch: Boolean,
    )

    private val isoCountries by lazy { Locale.getISOCountries().toSet() }
    private val aliases = mapOf(
        "UK" to "GB",
        "USA" to "US",
        "U.S.A" to "US",
        "UAE" to "AE",
        "KSA" to "SA",
        "RUS" to "RU",
        "KOR" to "KR",
        "PRC" to "CN",
        "ROC" to "TW",
    )
    private val alpha3Countries by lazy {
        isoCountries.mapNotNull { code ->
            val alpha3 = Locale("", code).isO3Country
            alpha3.takeIf { it.length == 3 && it != code }?.let { it to code }
        }.toMap()
    }
    private val countryNames by lazy {
        val locales = listOf(
            Locale.ENGLISH,
            Locale.SIMPLIFIED_CHINESE,
            Locale.TRADITIONAL_CHINESE,
            Locale.JAPANESE,
            Locale.KOREAN,
            Locale.forLanguageTag("ru"),
            Locale.FRENCH,
            Locale.GERMAN,
            Locale.forLanguageTag("es"),
            Locale.forLanguageTag("pt"),
            Locale.forLanguageTag("ar"),
        )
        buildMap {
            for (code in isoCountries) {
                val countryLocale = Locale("", code)
                for (language in locales) {
                    val name = countryLocale.getDisplayCountry(language)
                    val normalized = normalizeWords(name)
                    if (normalized.isNotEmpty() && normalized != code.lowercase(Locale.ROOT)) {
                        putIfAbsent(normalized, code)
                    }
                }
            }
            put("usa", "US")
            put("uk", "GB")
            put("uae", "AE")
            put("south korea", "KR")
            put("north korea", "KP")
            put("hong kong", "HK")
            put("香港", "HK")
            put("香港特别行政区", "HK")
            put("macao", "MO")
            put("macau", "MO")
            put("taiwan", "TW")
        }.entries.sortedByDescending { it.key.length }
    }
    private val textCode = Regex("(?<![\\p{L}\\p{N}])([A-Z]{2,3})(?![\\p{L}\\p{N}])")

    fun match(name: String): Match {
        val flag = flagCountryCode(name)
        val text = textCountryCode(name)
        return Match(
            countryCode = flag ?: text,
            flagCountryCode = flag,
            textCountryCode = text,
            mismatch = flag != null && text != null && flag != text,
        )
    }

    private fun flagCountryCode(value: String): String? {
        var offset = 0
        while (offset < value.length) {
            val first = value.codePointAt(offset)
            val firstLength = Character.charCount(first)
            if (isRegionalIndicator(first)) {
                val secondOffset = offset + firstLength
                if (secondOffset < value.length) {
                    val second = value.codePointAt(secondOffset)
                    if (isRegionalIndicator(second)) {
                        val firstLetter = 'A' + (first - REGIONAL_INDICATOR_BASE)
                        val secondLetter = 'A' + (second - REGIONAL_INDICATOR_BASE)
                        return normalizeCode("$firstLetter$secondLetter")
                    }
                }
            }
            offset += firstLength
        }
        return null
    }

    private fun textCountryCode(value: String): String? {
        val searchable = normalizeCharacters(value)
        var bestIndex = Int.MAX_VALUE
        var bestCode: String? = null
        for (match in textCode.findAll(searchable)) {
            val token = match.groupValues[1]
            if (token == "TG" && searchable.regionMatches(match.range.last + 1, ":@", 0, 2)) continue
            normalizeCode(token)?.let { if (match.range.first < bestIndex) { bestIndex = match.range.first; bestCode = it } }
        }
        // Positions of both kinds are indexes into [searchable], so "leftmost" is comparable.
        nameMatch(words(searchable))?.let { (index, code) -> if (index < bestIndex) { bestIndex = index; bestCode = code } }
        return bestCode
    }

    private fun normalizeCode(value: String): String? {
        val code = value.uppercase(Locale.ROOT)
        aliases[code]?.let { return it }
        alpha3Countries[code]?.let { return it }
        return code.takeIf { it in isoCountries }
    }

    private fun normalizeCharacters(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
        return buildString(normalized.length) {
            var offset = 0
            while (offset < normalized.length) {
                val codePoint = normalized.codePointAt(offset)
                val type = Character.getType(codePoint)
                if (type != Character.FORMAT.toInt() &&
                    type != Character.NON_SPACING_MARK.toInt() &&
                    type != Character.ENCLOSING_MARK.toInt()
                ) {
                    appendCodePoint(codePoint)
                }
                offset += Character.charCount(codePoint)
            }
        }
    }

    /** Lower-cased letters and digits separated by single spaces; [sourceIndex] maps each char back to the input. */
    private class Words(val text: String, val sourceIndex: IntArray)

    private fun words(value: String): Words {
        val out = StringBuilder(value.length)
        val source = IntArray(value.length * 2 + 2)
        var pendingSpace = false
        var offset = 0
        while (offset < value.length) {
            val codePoint = value.codePointAt(offset)
            if (Character.isLetterOrDigit(codePoint)) {
                if (pendingSpace && out.isNotEmpty()) {
                    source[out.length] = offset
                    out.append(' ')
                }
                val start = out.length
                out.appendCodePoint(Character.toLowerCase(codePoint))
                for (index in start until out.length) source[index] = offset
                pendingSpace = false
            } else {
                pendingSpace = true
            }
            offset += Character.charCount(codePoint)
        }
        return Words(out.toString(), source)
    }

    private fun normalizeWords(value: String): String = words(normalizeCharacters(value)).text

    private class NameTables(
        val ascii: Map<String, String>,
        val maxAsciiWords: Int,
        val nonAsciiByFirstChar: Map<Char, List<Pair<String, String>>>,
    )

    /** Built once: whole-word (ASCII) names by hash, other scripts bucketed by their first char. */
    private val nameTables by lazy {
        val ascii = HashMap<String, String>()
        val others = ArrayList<Pair<String, String>>()
        for ((name, code) in countryNames) {
            if (name.any { it.code > 0x7F }) others += name to code else ascii[name] = code
        }
        NameTables(
            ascii,
            ascii.keys.maxOfOrNull { key -> key.count { it == ' ' } + 1 } ?: 1,
            others.sortedByDescending { it.first.length }.groupBy { it.first[0] },
        )
    }

    /** The leftmost country name in [words] as (index into the text the words came from, code). */
    private fun nameMatch(words: Words): Pair<Int, String>? {
        val text = words.text
        val tables = nameTables
        var best: Pair<Int, String>? = null

        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        var position = 0
        while (position < text.length) {
            var end = position
            while (end < text.length && text[end] != ' ') end++
            starts += position
            ends += end
            position = end + 1
        }
        asciiScan@ for (first in starts.indices) {
            for (count in minOf(tables.maxAsciiWords, starts.size - first) downTo 1) {
                val code = tables.ascii[text.substring(starts[first], ends[first + count - 1])]
                if (code != null) {
                    best = words.sourceIndex[starts[first]] to code
                    break@asciiScan
                }
            }
        }

        for (index in text.indices) {
            val bucket = tables.nonAsciiByFirstChar[text[index]] ?: continue
            val hit = bucket.firstOrNull { text.startsWith(it.first, index) } ?: continue
            val sourceIndex = words.sourceIndex[index]
            if (best == null || sourceIndex < best.first) best = sourceIndex to hit.second
            break
        }
        return best
    }

    private fun isRegionalIndicator(codePoint: Int): Boolean =
        codePoint in REGIONAL_INDICATOR_BASE..REGIONAL_INDICATOR_LAST

    private const val REGIONAL_INDICATOR_BASE = 0x1F1E6
    private const val REGIONAL_INDICATOR_LAST = 0x1F1FF
}
