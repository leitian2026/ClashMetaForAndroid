package com.github.kr328.clash.design.custom

import java.util.Locale

// CUSTOM (CUSTOM.md #1, #55, not upstream): the text in front of an address on a node card of the proxy page:
// the flag and the country's name in the language of the app ("🇺🇸 美国"). A card is drawn again and again (the
// spinner of the lightning button, scrolling), so the text of each country is built once and kept. A country's name
// never changes, so no expiry is needed; the cache is emptied when the language of the app changes.
object ProxyIpCardCountry {
    private var localeTag = ""
    private val cache = HashMap<String, String>()

    /** Flag and name of the country, "" when [code] is not a two-letter code. */
    @Synchronized
    fun text(code: String?): String {
        if (code.isNullOrEmpty()) return ""

        val tag = Locale.getDefault().toLanguageTag()

        if (tag != localeTag) {
            cache.clear()
            localeTag = tag
        }

        return cache.getOrPut(code.uppercase(Locale.US)) {
            val label = CountryName.label(code)

            if (label == "-") "" else label
        }
    }
}
