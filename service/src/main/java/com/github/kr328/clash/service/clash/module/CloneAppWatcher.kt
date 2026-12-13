package com.github.kr328.clash.service.clash.module

import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import com.github.kr328.clash.common.custom.CrossUser
import kotlinx.coroutines.channels.Channel

// CUSTOM (changes.md #181): 其他使用者空间（分身、工作资料）里装卸应用时，系统不会把包广播发给本空间，
// 这里用 LauncherApps 的回调补一个事件；只关心其他空间，本空间的变化仍由包广播负责，避免重复重载。
class CloneAppWatcher(context: Context) {
    private val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    val changed = Channel<Unit>(Channel.CONFLATED)

    private val callback = object : LauncherApps.Callback() {
        private fun notify(user: UserHandle?) {
            if (user != null && user.hashCode() != CrossUser.selfUserId) changed.trySend(Unit)
        }

        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = notify(user)
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = notify(user)
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = notify(user)
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = notify(user)
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = notify(user)
    }

    fun start() {
        runCatching { launcherApps?.registerCallback(callback) }
    }

    fun stop() {
        runCatching { launcherApps?.unregisterCallback(callback) }
    }
}
