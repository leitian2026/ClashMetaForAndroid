package com.github.kr328.clash.design.model

import android.graphics.drawable.Drawable
import com.github.kr328.clash.common.compat.CrossUser

data class AppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val installTime: Long,
    val updateDate: Long,
    /** User (profile) that owns this app, differs from the current user for app clones. */
    val userId: Int = CrossUser.selfUserId,
) {
    /** Unique selection key: package name, or "package:userId" for clones. */
    val key: String
        get() = CrossUser.key(packageName, userId)

    val isClone: Boolean
        get() = userId != CrossUser.selfUserId
}
