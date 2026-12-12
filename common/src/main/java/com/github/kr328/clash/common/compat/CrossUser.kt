package com.github.kr328.clash.common.compat

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle

/**
 * Enumerate apps installed in other users / profiles (app clones, dual apps, work profile ...).
 *
 * Two sources are used:
 *  1. Hidden `PackageManager.getInstalledPackagesAsUser`, which needs INTERACT_ACROSS_USERS
 *     (can be granted by adb) and gives the full package list.
 *  2. `LauncherApps`, which needs no permission but only returns launchable apps in
 *     profiles belonging to the same profile group.
 */
object CrossUser {
    private const val PER_USER_RANGE = 100000

    /** Extra user ids that are probed when the hidden API is usable (dual apps on common ROMs). */
    private val PROBE_USER_IDS = (10..20).toList() + listOf(95, 96, 999)

    val selfUserId: Int
        get() = Process.myUid() / PER_USER_RANGE

    class Entry(
        val userId: Int,
        val user: UserHandle?,
        val info: ApplicationInfo,
        val installTime: Long,
        val updateTime: Long,
        /** null means unknown (launcher source) */
        val requestInternet: Boolean?,
    ) {
        val packageName: String get() = info.packageName
        val uid: Int get() = info.uid
    }

    /** Key used when persisting selections: plain package name for the own user, "pkg:userId" otherwise. */
    fun key(packageName: String, userId: Int): String =
        if (userId == selfUserId) packageName else "$packageName:$userId"

    fun packageOf(key: String): String = key.substringBefore(':')

    fun userIdOf(key: String): Int = key.substringAfter(':', "").toIntOrNull() ?: selfUserId

    private val UserHandle.id: Int
        get() = hashCode() // UserHandle#hashCode() returns the user id

    fun query(context: Context): List<Entry> {
        val result = LinkedHashMap<String, Entry>()

        // Source 1: hidden API
        val viaHidden = queryHidden(context)
        viaHidden.forEach { result["${it.userId}/${it.packageName}"] = it }

        // Source 2: launcher (fills in what the hidden API could not see)
        queryLauncher(context).forEach {
            result.putIfAbsent("${it.userId}/${it.packageName}", it)
        }

        return result.values.toList()
    }

    private fun queryHidden(context: Context): List<Entry> {
        val method = runCatching {
            PackageManager::class.java.getMethod(
                "getInstalledPackagesAsUser",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull() ?: return emptyList()

        val pm = context.packageManager
        val self = selfUserId

        fun load(userId: Int): List<PackageInfo>? = runCatching {
            @Suppress("UNCHECKED_CAST", "NewApi")
            method.invoke(pm, PackageManager.GET_PERMISSIONS, userId) as? List<PackageInfo>
        }.getOrNull()

        // Verify the hidden API is actually usable (permission granted) before probing.
        if (load(self) == null) return emptyList()

        val candidates = LinkedHashSet<Int>()
        runCatching {
            (context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps)?.profiles?.forEach { candidates += it.id }
        }
        candidates += PROBE_USER_IDS
        candidates.remove(self)

        val entries = ArrayList<Entry>()

        for (userId in candidates) {
            val packages = load(userId) ?: continue
            val handle = userHandleOf(userId)

            for (p in packages) {
                val app = p.applicationInfo ?: continue

                entries += Entry(
                    userId = userId,
                    user = handle,
                    info = app,
                    installTime = p.firstInstallTime,
                    updateTime = p.lastUpdateTime,
                    requestInternet = p.requestedPermissions
                        ?.contains(android.Manifest.permission.INTERNET) == true,
                )
            }
        }

        return entries
    }

    private fun queryLauncher(context: Context): List<Entry> {
        val launcherApps = (context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps) ?: return emptyList()
        val self = selfUserId

        val profiles = runCatching { launcherApps.profiles }.getOrNull() ?: return emptyList()

        val entries = ArrayList<Entry>()

        for (profile in profiles) {
            if (profile.id == self) continue

            val activities = runCatching { launcherApps.getActivityList(null, profile) }
                .getOrNull() ?: continue

            for (a in activities) {
                val app = a.applicationInfo
                val installTime = if (Build.VERSION.SDK_INT >= 24) a.firstInstallTime else 0L

                entries += Entry(
                    userId = profile.id,
                    user = profile,
                    info = app,
                    installTime = installTime,
                    updateTime = installTime,
                    requestInternet = null,
                )
            }
        }

        return entries.distinctBy { "${it.userId}/${it.packageName}" }
    }

    private fun userHandleOf(userId: Int): UserHandle? {
        // UserHandle.of(int) / UserHandle(int) are not visible at compile time, use reflection
        runCatching {
            return UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType)
                .invoke(null, userId) as? UserHandle
        }

        runCatching {
            return UserHandle::class.java.getConstructor(Int::class.javaPrimitiveType)
                .newInstance(userId) as? UserHandle
        }

        return null
    }
}
