package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite

/** Small plan helpers kept outside the subscription-update applier. */
internal object ProxyIpSourcePlan {
    data class HostsResult(
        val text: String?,
        val originalEntry: String = "",
        val unsupported: Boolean = false,
    )

    fun hosts(
        targetText: String,
        rule: ProxyIpSourceRule,
        entries: Map<String, List<String>>,
    ): HostsResult {
        if (rule.hostsOriginalEntry.isNotEmpty()) {
            return HostsResult(
                ProxyIpTextRewrite.replaceHostsBlock(targetText, rule.targetUuid, entries),
                rule.hostsOriginalEntry,
            )
        }
        val scan = ProxyHostsKeyScanner.scan(targetText)
        val existing = scan.keys.firstOrNull { it.name == rule.hostsDomain }
        if (existing != null) {
            if (!existing.supported) return HostsResult(null, unsupported = true)
            if (existing.managed) {
                return HostsResult(ProxyIpTextRewrite.replaceHostsBlock(targetText, rule.targetUuid, entries))
            }
            val takeover = ProxyIpTextRewrite.takeOverHostsEntry(
                targetText, rule.targetUuid, existing, entries,
            ) ?: return HostsResult(null, unsupported = true)
            return HostsResult(takeover.text, takeover.originalEntry)
        }
        if (!scan.supported && (!scan.hasHostsSection || scan.keys.isEmpty())) {
            return HostsResult(null, unsupported = true)
        }
        return HostsResult(ProxyIpTextRewrite.replaceHostsBlock(targetText, rule.targetUuid, entries))
    }

    fun targetCountry(
        nodeName: String,
        manual: Map<String, String>,
        recognized: String?,
        previous: Map<String, String>,
    ): String? = manual[nodeName] ?: recognized ?: previous[nodeName]
}
