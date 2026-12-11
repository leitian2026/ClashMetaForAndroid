package com.github.kr328.clash.design.preference

import android.view.View
import android.widget.TextView
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.custom.showGeoFileHelp
import com.github.kr328.clash.design.util.layoutInflater

fun PreferenceScreen.geoFileImport(
    title: Int,
    summary: Int,
    helpTitle: Int,
    helpMessage: Int,
    clicked: () -> Unit,
): Preference {
    val view = context.layoutInflater.inflate(R.layout.preference_geofile_info, root, false)

    view.findViewById<TextView>(R.id.title_view).text = context.getText(title)
    view.findViewById<TextView>(R.id.summary_view).text = context.getText(summary)
    view.findViewById<View>(R.id.help_button).setOnClickListener {
        showGeoFileHelp(context, helpTitle, helpMessage)
    }
    view.setOnClickListener { clicked() }

    val preference = object : Preference {
        override val view: View
            get() = view
    }

    addElement(preference)
    return preference
}
