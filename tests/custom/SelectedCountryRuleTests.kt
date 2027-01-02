package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.custom.SelectedCountryRule

object SelectedCountryRuleTests {
    fun run() {
        check(!SelectedCountryRule.known(emptyList()), "selectedCountry: no address")
        check(!SelectedCountryRule.known(listOf("" to false)), "selectedCountry: unknown")
        check(SelectedCountryRule.known(listOf("" to false, "JP" to false)), "selectedCountry: none in use, one known")
        check(SelectedCountryRule.known(listOf("US" to true, "" to false)), "selectedCountry: used one known")
        check(!SelectedCountryRule.known(listOf("" to true, "JP" to false)), "selectedCountry: used one unknown")
    }
}
