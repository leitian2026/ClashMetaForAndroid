package com.github.kr328.clash.common.custom

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * CUSTOM #180: display-only Chinese names for the country codes of the country-IP feature: "US" -> "US 美国".
 * Stored texts, history and rule data keep the bare codes (other code reads them); only what is drawn goes through here.
 * Names come from the system's own country list (no table in the app) and are cached per code.
 */
object ProxyIpCountryText {
    private val shorter = mapOf("HK" to "香港", "MO" to "澳门", "TW" to "台湾", "CN" to "中国") // the system's long official names
    private val iso: Set<String> by lazy { Locale.getISOCountries().toSet() }
    private val cache = ConcurrentHashMap<String, String>()
    private val token = Regex("(?<![A-Za-z0-9@._:/\\-])[A-Z]{2}(?![A-Za-z0-9@._:/\\-])")

    /** True for a two-letter upper-case code the system knows. */
    fun isCode(text: String): Boolean = text.length == 2 && text[0] in 'A'..'Z' && text[1] in 'A'..'Z' && text in iso

    /** The Chinese name of [code], or null when it is not a known code or the system has no name for it. */
    fun name(code: String): String? {
        if (!isCode(code)) return null
        cache[code]?.let { return it.ifEmpty { null } }
        val found = shorter[code]
            ?: Locale("", code).getDisplayCountry(Locale.SIMPLIFIED_CHINESE).takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
        cache[code] = found.orEmpty()
        return found
    }

    /** "US 美国"; the bare text when it is not a known code or has no name. */
    fun label(code: String): String = name(code)?.let { "$code $it" } ?: code

    /** [label] for a history / written key; a key that is not a country code (a node or hosts key) is returned as it is. */
    fun keyLabel(key: String): String = label(key)

    /** Adds the name after every stand-alone country code in [text] (not inside words, node names with "-", "." or ":"). Call once per text. */
    fun decorate(text: String): String =
        if (text.length < 2) text else token.replace(text) { match -> label(match.value) }
}
