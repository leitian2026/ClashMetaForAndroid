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
            put("macao", "MO")
            put("macau", "MO")
            put("taiwan", "TW")
        }.entries.sortedByDescending { it.key.length }
    }
    private val textCode = Regex("(?<![\\p{L}\\p{N}])([A-Za-z]{2,3})(?![\\p{L}\\p{N}])")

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
        for (match in textCode.findAll(searchable)) {
            val token = match.groupValues[1].uppercase(Locale.ROOT)
            // Telegram channel labels commonly use "TG:@..."; do not treat that label as Togo.
            if (token == "TG" && searchable.regionMatches(match.range.last + 1, ":@", 0, 2)) continue
            normalizeCode(token)?.let { return it }
        }
        val words = normalizeWords(searchable)
        for ((countryName, code) in countryNames) {
            if (containsCountryName(words, countryName)) return code
        }
        return null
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

    private fun normalizeWords(value: String): String {
        val normalized = normalizeCharacters(value).lowercase(Locale.ROOT)
        return buildString(normalized.length) {
            var pendingSpace = false
            var offset = 0
            while (offset < normalized.length) {
                val codePoint = normalized.codePointAt(offset)
                if (Character.isLetterOrDigit(codePoint)) {
                    if (pendingSpace && isNotEmpty()) append(' ')
                    appendCodePoint(codePoint)
                    pendingSpace = false
                } else {
                    pendingSpace = true
                }
                offset += Character.charCount(codePoint)
            }
        }
    }

    private fun containsCountryName(text: String, countryName: String): Boolean {
        if (countryName.any { it.code > 0x7F }) return text.contains(countryName)
        return Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(countryName) + "(?![\\p{L}\\p{N}])")
            .containsMatchIn(text)
    }

    private fun isRegionalIndicator(codePoint: Int): Boolean =
        codePoint in REGIONAL_INDICATOR_BASE..REGIONAL_INDICATOR_LAST

    private const val REGIONAL_INDICATOR_BASE = 0x1F1E6
    private const val REGIONAL_INDICATOR_LAST = 0x1F1FF
}
