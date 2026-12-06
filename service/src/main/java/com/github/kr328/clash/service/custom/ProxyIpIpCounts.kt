package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpBackup
import com.github.kr328.clash.service.util.importedDir

/**
 * CUSTOM #180: how many IPs each country of a source has, for the country pickers. Only reads what is already known
 * (the scan cache and the resolved-IP cache): no core query, no network. A country with a domain node that has no
 * cached answer is marked partial.
 */
internal object ProxyIpIpCounts {
    fun encoded(context: Context, sourceUuid: String): String {
        if (sourceUuid.isEmpty()) return ""
        ProxyIpResolvePersist.attach(context)
        val file = context.importedDir.resolve("$sourceUuid/config.yaml")
        if (!file.isFile || file.length() <= 0L || file.length() > ConfigUpdateSnapshot.MAX_BYTES) return ""
        val indexed = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() } ?: return ""
        val servers = LinkedHashMap<String, ArrayList<String>>()
        indexed.scan.nodes.forEachIndexed { index, node ->
            val code = indexed.matches.getOrNull(index)?.countryCode ?: return@forEachIndexed
            servers.getOrPut(code) { ArrayList() }.add(node.server.trim())
        }
        val domains = servers.values.flatten().filter(ProxyIpSourceDomains::isDomain).map { it.lowercase().trimEnd('.') }.toSet()
        val stamp = ProxyIpResolveCache.Stamp(sourceUuid, file.lastModified(), file.length())
        val resolved = ProxyIpSourceCaches.resolve.lookup(stamp, domains)
        return ProxyIpBackup.encodeCounts(
            ProxyIpBackup.count(servers, resolved, ProxyIpSourceApplier::isPublicIpv4, ProxyIpSourceDomains::isDomain),
        )
    }
}
