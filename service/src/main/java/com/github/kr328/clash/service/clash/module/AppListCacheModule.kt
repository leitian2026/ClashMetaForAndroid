package com.github.kr328.clash.service.clash.module

import android.app.Service
import android.content.Intent
import android.content.pm.PackageInfo
import com.github.kr328.clash.common.custom.CrossUser // CUSTOM: 分身应用 uid
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.Clash
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select // CUSTOM: 分身空间包变化
import java.util.concurrent.TimeUnit

class AppListCacheModule(service: Service) : Module<Unit>(service) {
    private fun PackageInfo.uniqueUidName(): String =
        if (sharedUserId?.isNotBlank() == true) sharedUserId!! else packageName

    private fun reload() {
        val packages = service.packageManager.getInstalledPackages(0)
            .filter { it.applicationInfo != null }
            .groupBy { it.uniqueUidName() }
            .map { (_, v) ->
                val info = v[0]

                if (v.size == 1) {
                    // Force use package name if only one app in a single sharedUid group
                    // Example: firefox

                    info.applicationInfo!!.uid to info.packageName
                } else {
                    info.applicationInfo!!.uid to info.uniqueUidName()
                }
            }

        // CUSTOM: 分身应用 uid 不同、包名相同，补进去让 PROCESS-NAME 规则对分身生效
        val clones = runCatching {
            CrossUser.query(service, withPermissions = false).groupBy { it.uid }.map { (uid, v) -> uid to v[0].packageName }
        }.getOrDefault(emptyList())

        Clash.notifyInstalledAppsChanged((packages + clones).distinctBy { it.first })

        Log.d("Installed ${packages.size} packages cached")
    }

    override suspend fun run() {
        val packageChanged = receiveBroadcast(false, Channel.CONFLATED) {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }

        val clones = CloneAppWatcher(service) // CUSTOM: 分身空间包变化
        clones.start()

        try {
            while (true) {
                reload()

                select<Unit> { // CUSTOM: 本空间包广播 或 分身空间回调
                    packageChanged.onReceive { }
                    clones.changed.onReceive { }
                }

                delay(TimeUnit.SECONDS.toMillis(10))
            }
        } finally {
            clones.stop() // CUSTOM
        }
    }
}