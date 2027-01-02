package com.github.kr328.clash.custom

// CUSTOM (CUSTOM.md #1): whether a card already shows the country of the address the node uses.
object SelectedCountryRule {
    /** [addresses]: country ("" = unknown) to in use. Without a used one, any known country is enough. */
    fun known(addresses: List<Pair<String, Boolean>>): Boolean {
        val used = addresses.filter { it.second }.ifEmpty { addresses }

        return used.any { it.first.isNotEmpty() }
    }
}
