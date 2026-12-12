package com.github.kr328.clash.design.custom

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.github.kr328.clash.common.compat.foreground
import com.github.kr328.clash.common.custom.CrossUser
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.model.AppInfo

// CUSTOM: 访问控制应用列表加入分身应用。packageName 填选择键（"包名:使用者ID"），
// 这样上游的选择、搜索、全选、导入导出都不用改。
object CloneApps {
    fun load(context: Context, includeSystem: Boolean): List<AppInfo> {
        val pm = context.packageManager
        val suffix = context.getString(R.string.access_control_clone_suffix)

        return runCatching {
            CrossUser.query(context).asSequence()
                .filter { it.packageName != context.packageName }
                .filter { it.requestInternet != false }
                .filter { includeSystem || it.info.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
                .map { toAppInfo(pm, it, suffix) }
                .toList()
        }.getOrDefault(emptyList())
    }

    private fun toAppInfo(pm: PackageManager, e: CrossUser.Entry, suffix: String): AppInfo {
        var icon = e.info.loadIcon(pm)
        val user = e.user

        if (user != null) {
            icon = runCatching { pm.getUserBadgedIcon(icon, user) }.getOrDefault(icon)
        }

        return AppInfo(
            packageName = e.key,
            icon = icon.foreground(),
            label = e.info.loadLabel(pm).toString() + " " + suffix,
            installTime = e.installTime,
            updateDate = e.updateTime,
        )
    }
}
