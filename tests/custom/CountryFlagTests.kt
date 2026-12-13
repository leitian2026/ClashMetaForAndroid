package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.CountryFlag

object CountryFlagTests {
    fun run() {
        val us = "\uD83C\uDDFA\uD83C\uDDF8"

        check(CountryFlag.of("US") == us, "countryFlag: US")
        check(CountryFlag.of("us") == us, "countryFlag: lower case")
        check(CountryFlag.of("US") == CountryFlag.of("us"), "countryFlag: repeated call same result")
        check(CountryFlag.of("JP") != CountryFlag.of("PJ"), "countryFlag: letter order matters")
        check(CountryFlag.of(null) == "", "countryFlag: null")
        check(CountryFlag.of("USA") == "", "countryFlag: three letters")
        check(CountryFlag.of("U1") == "", "countryFlag: digit")
    }
}
