package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.util.importedDir
import java.util.UUID

/**
 * #180: what a subscription update does to the resolved IPs of its source. When the node list (names, servers, ports)
 * is the same as when the IPs were resolved, and that was less than 12 hours ago, the IPs stay and nothing is asked
 * again; otherwise they are dropped as before. Best effort: any problem drops them.
 */
internal object ProxyIpResolveRefresh {
    fun onSourceUpdated(context: Context, sourceUuid: UUID, updatedSourceText: String) {
        val key = sourceUuid.toString()
        try {
            ProxyIpResolvePersist.attach(context)
            val file = context.importedDir.resolve("$key/config.yaml")
            val indexed = ProxyIpSourceCaches.scans.getForText(file, updatedSourceText) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            val stamp = ProxyIpResolveCache.Stamp(key, file.lastModified(), file.length())
            ProxyIpSourceCaches.resolve.onSourceUpdated(stamp, ProxyIpSourceFingerprint.of(indexed.scan))
        } catch (_: Exception) {
            ProxyIpSourceCaches.resolve.clear(key)
        }
        ProxyIpResolvePersist.saveIfChanged()
    }
}
