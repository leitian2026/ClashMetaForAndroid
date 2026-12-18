package com.github.kr328.clash.design.custom

import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.preference.NullableTextAdapter
import com.github.kr328.clash.design.preference.PreferenceScreen
import com.github.kr328.clash.design.preference.editableText

// CUSTOM (CUSTOM.md #184, not upstream): the "auto test interval" line of the override page.
// Not set = keep the profile; empty or 0 = off; a number = every that many seconds (applied when a profile loads).
// Power: no work of its own, the value is only saved with the override settings.
fun PreferenceScreen.autoTestIntervalPreference(configuration: ConfigurationOverride) {
    editableText(
        value = configuration::autoTestInterval,
        adapter = NullableTextAdapter.Port,
        title = R.string.custom_auto_test_interval,
        placeholder = R.string.dont_modify,
        empty = R.string.custom_auto_test_off,
    )
}
