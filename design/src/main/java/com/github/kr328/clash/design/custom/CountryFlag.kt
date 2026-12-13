package com.github.kr328.clash.design.custom

// CUSTOM (CUSTOM.md #1, #7): "US" -> the flag emoji, "" for anything that is not a 2-letter code.
// The 676 possible flags never change, so each one is built once and kept (no expiry needed).
object CountryFlag {
    private val cache = arrayOfNulls<String>(26 * 26)

    fun of(code: String?): String {
        if (code == null || code.length != 2) return ""

        val a = code[0].uppercaseChar()
        val b = code[1].uppercaseChar()

        if (a !in 'A'..'Z' || b !in 'A'..'Z') return ""

        val index = (a - 'A') * 26 + (b - 'A')

        cache[index]?.let { return it }

        val base = 0x1F1E6 - 'A'.code
        val flag = String(Character.toChars(base + a.code)) + String(Character.toChars(base + b.code))

        cache[index] = flag

        return flag
    }
}
