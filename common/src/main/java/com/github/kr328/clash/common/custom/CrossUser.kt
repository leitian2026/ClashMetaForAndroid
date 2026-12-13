package com.github.kr328.clash.common.custom

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle

// CUSTOM: 枚举其他使用者空间（分身、双开、工作资料夹）里的应用
object CrossUser {
    private const val PER_USER_RANGE = 100000
    private val PROBE_USER_IDS = (10..20).toList() + listOf(95, 96, 999)

    val selfUserId: Int
        get() = Process.myUid() / PER_USER_RANGE

    class Entry(
        val userId: Int,
        val user: UserHandle?,
        val info: ApplicationInfo,
        val installTime: Long,
        val updateTime: Long,
        /** null 表示未知（来自启动器列表） */
        val requestInternet: Boolean?,
    ) {
        val packageName: String get() = info.packageName
        val uid: Int get() = info.uid
        val key: String get() = CloneAppKey.make(packageName, userId, selfUserId)
    }

    private val UserHandle.id: Int
        get() = hashCode() // UserHandle#hashCode() 即使用者 ID

    /**
     * 事件触发时调用（打开列表、包变化）；不轮询、不缓存。
     * withPermissions=false 时不取权限列表（服务只要 uid 和包名），requestInternet 为 null。
     * 隐藏接口已查到的使用者不再用启动器重复查询。
     */
    fun query(context: Context, withPermissions: Boolean = true): List<Entry> {
        val result = LinkedHashMap<String, Entry>()
        val covered = HashSet<Int>()

        queryHidden(context, withPermissions, covered).forEach { result["${it.userId}/${it.packageName}"] = it }
        queryLauncher(context, covered).forEach { result.putIfAbsent("${it.userId}/${it.packageName}", it) }

        return result.values.toList()
    }

    private fun canCrossUser(context: Context): Boolean =
        listOf("android.permission.INTERACT_ACROSS_USERS", "android.permission.INTERACT_ACROSS_USERS_FULL")
            .any { context.checkCallingOrSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun launcherApps(context: Context): LauncherApps? =
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    private fun queryHidden(context: Context, withPermissions: Boolean, covered: MutableSet<Int>): List<Entry> {
        val method = runCatching {
            PackageManager::class.java.getMethod(
                "getInstalledPackagesAsUser",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull() ?: return emptyList()

        // 没授予 INTERACT_ACROSS_USERS 就不探测（本空间查询不需要权限，所以不能再用它来试）
        if (!canCrossUser(context)) return emptyList()

        val pm = context.packageManager
        val self = selfUserId
        val flags = if (withPermissions) PackageManager.GET_PERMISSIONS else 0

        fun load(userId: Int): List<PackageInfo>? = runCatching {
            @Suppress("UNCHECKED_CAST")
            method.invoke(pm, flags, userId) as? List<PackageInfo>
        }.getOrNull()

        val candidates = LinkedHashSet<Int>()
        runCatching { launcherApps(context)?.profiles?.forEach { candidates += it.id } }
        candidates += PROBE_USER_IDS
        candidates.remove(self)

        val entries = ArrayList<Entry>()

        for (userId in candidates) {
            val packages = load(userId) ?: continue
            if (packages.isNotEmpty()) covered += userId
            val handle = userHandleOf(userId)

            for (p in packages) {
                val app = p.applicationInfo ?: continue

                entries += Entry(
                    userId = userId,
                    user = handle,
                    info = app,
                    installTime = p.firstInstallTime,
                    updateTime = p.lastUpdateTime,
                    requestInternet = if (withPermissions) {
                        p.requestedPermissions?.contains(android.Manifest.permission.INTERNET) == true
                    } else {
                        null
                    },
                )
            }
        }

        return entries
    }

    private fun queryLauncher(context: Context, skipUsers: Set<Int>): List<Entry> {
        val apps = launcherApps(context) ?: return emptyList()
        val self = selfUserId
        val profiles = runCatching { apps.profiles }.getOrNull() ?: return emptyList()
        val entries = ArrayList<Entry>()

        for (profile in profiles) {
            if (profile.id == self || profile.id in skipUsers) continue

            val activities = runCatching { apps.getActivityList(null, profile) }
                .getOrNull() ?: continue

            for (a in activities) {
                val installTime = if (Build.VERSION.SDK_INT >= 24) a.firstInstallTime else 0L

                entries += Entry(
                    userId = profile.id,
                    user = profile,
                    info = a.applicationInfo,
                    installTime = installTime,
                    updateTime = installTime,
                    requestInternet = null,
                )
            }
        }

        return entries.distinctBy { "${it.userId}/${it.packageName}" }
    }

    private fun userHandleOf(userId: Int): UserHandle? {
        // UserHandle.of(int) 编译期不可见，用反射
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
