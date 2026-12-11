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
    val rootView = context.layoutInflater.inflate(R.layout.preference_geofile_info, root, false)

    rootView.findViewById<TextView>(R.id.title_view).text = context.getText(title)
    rootView.findViewById<TextView>(R.id.summary_view).text = context.getText(summary)
    rootView.findViewById<View>(R.id.help_button).setOnClickListener {
        showGeoFileHelp(context, helpTitle, helpMessage)
    }
    rootView.setOnClickListener { clicked() }

    val preference = object : Preference {
        override val view: View
            get() = rootView
    }

    addElement(preference)
    return preference
}
