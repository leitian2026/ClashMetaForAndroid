package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.util.importedDir

/**
 * CUSTOM #180: the "解析域名" button of the country pickers. Resolves the source's domains that have no cached answer
 * through the core, so the pickers' IP counts become real figures. It only runs when the user presses the button (no
 * polling, no background work). The answers go into the same resolve cache the runs use (policy B), so a later preview
 * or apply reuses them instead of asking again; the events that clear that cache clear these answers too.
 */
internal object ProxyIpCountsResolver {
    private const val BATCH = 20 // one core query per batch: a stuck query costs one batch, not the whole list
    private const val MAX_DOMAINS = 100 // per press; a second press continues with what is still missing

    /** The text to show the user; empty when everything that could be asked has an answer now. */
    fun run(context: Context, sourceUuid: String): String {
        if (sourceUuid.isEmpty()) return "还没有选择来源订阅"
        if (!CoreLoadedState.isLoaded) return "核心未载入配置，无法解析域名"
        if (!ProxyIpNetworkState.online) return "没有网络，无法解析域名"
        ProxyIpResolvePersist.attach(context)
        val file = context.importedDir.resolve("$sourceUuid/config.yaml")
        if (!file.isFile || file.length() !in 1L..ConfigUpdateSnapshot.MAX_BYTES) return "来源配置读取失败"
        val indexed = ProxyIpSourceCaches.scans.get(file) { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?: return "来源配置读取失败"
        val stamp = ProxyIpResolveCache.Stamp(sourceUuid, file.lastModified(), file.length())
        val domains = ProxyIpSourceDomains.of(indexed.scan, indexed.matches.mapNotNull { it.countryCode }.toSet(), indexed.matches)
        val missing = domains.filter { it !in ProxyIpSourceCaches.resolve.lookup(stamp, domains) }
        if (missing.isEmpty()) return "没有需要解析的域名"
        missing.take(MAX_DOMAINS).chunked(BATCH).forEach { ProxyIpDomainResolver.resolve(it.toSet(), stamp) }
        val left = domains.size - ProxyIpSourceCaches.resolve.lookup(stamp, domains).size
        return if (left == 0) "" else "还有 $left 个域名没有解析出 IPv4（失败的域名过一会儿再试，数量多时可再点一次）"
    }
}
