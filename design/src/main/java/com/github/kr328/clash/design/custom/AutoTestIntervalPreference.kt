package com.github.kr328.clash.design.custom

import androidx.appcompat.widget.ListPopupWindow
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.adapter.PopupListAdapter
import com.github.kr328.clash.design.dialog.requestModelTextInput
import com.github.kr328.clash.design.preference.ClickablePreference
import com.github.kr328.clash.design.preference.PreferenceScreen
import com.github.kr328.clash.design.preference.clickable
import com.github.kr328.clash.design.util.getPixels
import com.github.kr328.clash.design.util.measureWidth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// CUSTOM (CUSTOM.md #184, not upstream): the "auto test interval" line of the override page.
// Tap = a list: not modified (null) / off (0) / custom (asks for the seconds, a positive number).
// Applied when a profile loads. Power: no work of its own, the value is only saved with the override settings.
private const val ITEM_KEEP = 0
private const val ITEM_OFF = 1
private const val ITEM_CUSTOM = 2

fun PreferenceScreen.autoTestIntervalPreference(configuration: ConfigurationOverride) {
    val impl = clickable(title = R.string.custom_auto_test_interval)

    fun show(value: Int?) {
        impl.summary = when {
            value == null -> context.getText(R.string.dont_modify)
            value <= 0 -> context.getText(R.string.custom_auto_test_off)
            else -> context.getString(R.string.custom_auto_test_seconds, value)
        }
    }

    suspend fun save(value: Int?) {
        withContext(Dispatchers.IO) {
            configuration.autoTestInterval = value
        }

        show(value)
    }

    launch(Dispatchers.Main) {
        show(withContext(Dispatchers.IO) { configuration.autoTestInterval })

        impl.clicked {
            popupAutoTestMenu(impl, configuration.autoTestInterval) { save(it) }
        }
    }
}

private fun PreferenceScreen.popupAutoTestMenu(
    impl: ClickablePreference,
    current: Int?,
    save: suspend (Int?) -> Unit,
) {
    val texts = listOf(
        context.getText(R.string.dont_modify),
        context.getText(R.string.custom_auto_test_off),
        context.getText(R.string.custom_auto_test_custom),
    )
    val selected = when {
        current == null -> ITEM_KEEP
        current <= 0 -> ITEM_OFF
        else -> ITEM_CUSTOM
    }

    ListPopupWindow(context).apply {
        val adapter = PopupListAdapter(context, texts, selected)

        setAdapter(adapter)

        anchorView = impl.view

        width = adapter.measureWidth(context)
            .coerceAtLeast(context.getPixels(R.dimen.dialog_menu_min_width))

        isModal = true

        horizontalOffset = context.getPixels(R.dimen.item_header_component_size) +
                context.getPixels(R.dimen.item_header_margin) * 2

        setOnItemClickListener { _, _, position, _ ->
            dismiss()

            launch(Dispatchers.Main) {
                when (position) {
                    ITEM_KEEP -> save(null)
                    ITEM_OFF -> save(0)
                    else -> askSeconds(current, save)
                }
            }
        }

        show()
    }
}

// Cancel / empty keeps the old value; only a positive whole number is accepted (the OK button is off otherwise).
private suspend fun PreferenceScreen.askSeconds(current: Int?, save: suspend (Int?) -> Unit) {
    val initial = if (current != null && current > 0) current.toString() else ""

    val text = context.requestModelTextInput(
        initial = initial,
        title = context.getText(R.string.custom_auto_test_interval),
        hint = context.getText(R.string.custom_auto_test_input_hint),
        validator = { (it.toIntOrNull() ?: 0) > 0 },
    )

    val seconds = text.toIntOrNull() ?: return

    if (seconds > 0 && seconds != current) {
        save(seconds)
    }
}
