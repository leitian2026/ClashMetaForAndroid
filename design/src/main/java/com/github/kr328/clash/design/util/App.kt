package com.github.kr328.clash.design.util

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.github.kr328.clash.common.compat.CrossUser
import com.github.kr328.clash.common.compat.foreground
import com.github.kr328.clash.design.model.AppInfo

fun PackageInfo.toAppInfo(pm: PackageManager): AppInfo {
    return AppInfo(
        packageName = packageName,
        icon = applicationInfo!!.loadIcon(pm).foreground(),
        label = applicationInfo!!.loadLabel(pm).toString(),
        installTime = firstInstallTime,
        updateDate = lastUpdateTime,
    )
}

fun CrossUser.Entry.toAppInfo(pm: PackageManager, cloneSuffix: String): AppInfo {
    var icon = info.loadIcon(pm)
    val label = info.loadLabel(pm).toString()

    val userHandle = user
    if (userHandle != null) {
        icon = runCatching { pm.getUserBadgedIcon(icon, userHandle) }.getOrDefault(icon)
    }

    return AppInfo(
        packageName = packageName,
        icon = icon.foreground(),
        label = "$label $cloneSuffix",
        installTime = installTime,
        updateDate = updateTime,
        userId = userId,
    )
}
