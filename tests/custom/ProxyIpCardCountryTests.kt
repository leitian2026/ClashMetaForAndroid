package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.CountryFlag
import com.github.kr328.clash.design.custom.ProxyIpCardCountry

object ProxyIpCardCountryTests {
    fun run() {
        val us = ProxyIpCardCountry.text("US")

        check(us.startsWith(CountryFlag.of("US")), "cardCountry: starts with the flag")
        check(us.length > CountryFlag.of("US").length, "cardCountry: has a name after the flag")
        check(ProxyIpCardCountry.text("us") == us, "cardCountry: lower case")
        check(ProxyIpCardCountry.text("US") == us, "cardCountry: repeated call same result")
        check(ProxyIpCardCountry.text(null) == "", "cardCountry: null")
        check(ProxyIpCardCountry.text("") == "", "cardCountry: empty")
        check(ProxyIpCardCountry.text("USA") == "", "cardCountry: three letters")
        check(ProxyIpCardCountry.text("U1") == "", "cardCountry: digit")
    }
}
