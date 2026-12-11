package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

fun showGeoFileHelp(context: Context, title: Int, message: Int) {
    MaterialAlertDialogBuilder(context)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(android.R.string.ok, null)
        .show()
}

fun geoFileHelpResources(file: GeoFile): Pair<Int, Int> {
    return when (file) {
        GeoFile.GeoIp -> R.string.geofile_help_geoip_title to R.string.geofile_help_geoip_message
        GeoFile.GeoSite -> R.string.geofile_help_geosite_title to R.string.geofile_help_geosite_message
        GeoFile.Asn -> R.string.geofile_help_asn_title to R.string.geofile_help_asn_message
    }
}
