package com.github.kr328.clash.design.custom

import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.dialog.requestModelTextInput
import com.github.kr328.clash.design.preference.PreferenceScreen
import com.github.kr328.clash.design.preference.clickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// CUSTOM (CUSTOM.md #185, not upstream): the two group test values of the override page, in milliseconds.
// Empty = not set. Power: no work of its own, the values are only saved with the override settings.
fun PreferenceScreen.groupTestLimitPreferences(configuration: ConfigurationOverride) {
    limitPreference(R.string.custom_group_test_stop, { configuration.groupTestStop }) {
        configuration.groupTestStop = it
    }
    limitPreference(R.string.custom_group_test_warn, { configuration.groupTestWarn }) {
        configuration.groupTestWarn = it
    }
}

private fun PreferenceScreen.limitPreference(title: Int, get: () -> Int?, set: (Int?) -> Unit) {
    val impl = clickable(title = title)

    fun show(value: Int?) {
        impl.summary = if (value == null) context.getText(R.string.dont_modify)
        else context.getString(R.string.custom_group_test_ms, value)
    }

    launch(Dispatchers.Main) {
        show(withContext(Dispatchers.IO) { get() })

        impl.clicked {
            this@limitPreference.launch(Dispatchers.Main) {
                val current = get()
                val text = context.requestModelTextInput(
                    initial = current?.toString() ?: "",
                    title = context.getText(title),
                    hint = context.getText(R.string.custom_group_test_hint),
                    validator = { it.isEmpty() || (it.toIntOrNull() ?: 0) > 0 },
                )
                val value = text.toIntOrNull()

                if (value != current) {
                    withContext(Dispatchers.IO) { set(value) }
                    show(value)
                }
            }
        }
    }
}
