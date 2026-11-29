package com.github.kr328.clash.common.custom

import java.util.Locale

/** Country extraction for proxy node names. A leading flag takes precedence over text codes. */
object ProxyCountryMatcher {
    data class Match(
        val countryCode: String?,
        val flagCountryCode: String?,
        val textCountryCode: String?,
        val mismatch: Boolean,
    )

    private val isoCountries by lazy { Locale.getISOCountries().toSet() }
    private val textCode = Regex("(?<![A-Za-z])([A-Za-z]{2})(?![A-Za-z])")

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
                        val code = "$firstLetter$secondLetter"
                        return normalize(code)
                    }
                }
            }
            offset += firstLength
        }
        return null
    }

    private fun textCountryCode(value: String): String? {
        val searchable = buildString {
            var offset = 0
            while (offset < value.length) {
                val codePoint = value.codePointAt(offset)
                if (Character.getType(codePoint) != Character.FORMAT.toInt()) {
                    appendCodePoint(codePoint)
                }
                offset += Character.charCount(codePoint)
            }
        }
        for (match in textCode.findAll(searchable)) {
            val code = normalize(match.groupValues[1]) ?: continue
            return code
        }
        return null
    }

    private fun normalize(value: String): String? {
        val code = value.uppercase(Locale.ROOT)
        if (code == "UK") return "GB"
        return code.takeIf { it in isoCountries }
    }

    private fun isRegionalIndicator(codePoint: Int): Boolean =
        codePoint in REGIONAL_INDICATOR_BASE..REGIONAL_INDICATOR_LAST

    private const val REGIONAL_INDICATOR_BASE = 0x1F1E6
    private const val REGIONAL_INDICATOR_LAST = 0x1F1FF
}
