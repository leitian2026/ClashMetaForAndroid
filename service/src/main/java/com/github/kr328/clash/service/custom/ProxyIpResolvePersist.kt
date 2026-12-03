package com.github.kr328.clash.service.custom

import android.content.Context
import java.io.File

/**
 * #180: saves the resolved IPs of [ProxyIpSourceCaches] to a small file in the app cache directory and restores them
 * once after a process start, so a cold start does not ask the core for every domain again. Only IPs younger than
 * [ProxyIpResolveCache.UPDATE_KEEP_MS] are restored (an older file entry is dropped); failures are never saved. The file is written
 * only when the cache changed, and the system may delete it at any time (it is only a cache). Every problem is ignored.
 */
internal object ProxyIpResolvePersist {
    private const val FILE = "custom_ip_resolve_cache.txt"

    private var file: File? = null
    private var savedChanges = -1L

    /** Loads the saved IPs on the first call; later calls cost one flag check. */
    @Synchronized
    fun attach(context: Context) {
        if (file != null) return
        val target = context.applicationContext.cacheDir.resolve(FILE)
        file = target
        runCatching {
            if (target.isFile && target.length() in 1L..MAX_BYTES) {
                ProxyIpSourceCaches.resolve.importSaved(ProxyIpResolveSnapshot.decode(target.readText(Charsets.UTF_8)))
            }
        }
        savedChanges = ProxyIpSourceCaches.resolve.changes
    }

    @Synchronized
    fun saveIfChanged() {
        val target = file ?: return
        val now = ProxyIpSourceCaches.resolve.changes
        if (now == savedChanges) return
        savedChanges = now
        runCatching {
            val saved = ProxyIpSourceCaches.resolve.exportSaved()
            if (saved.isEmpty()) {
                target.delete()
            } else {
                val temp = File(target.path + ".tmp")
                temp.writeText(ProxyIpResolveSnapshot.encode(saved), Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    target.delete()
                    temp.renameTo(target)
                }
            }
        }
    }

    private const val MAX_BYTES = 2L * 1024 * 1024
}
