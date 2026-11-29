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
        val duplicate: Boolean = false,
    )

    fun hosts(
        targetText: String,
        rule: ProxyIpSourceRule,
        entries: Map<String, List<String>>,
    ): HostsResult {
        val marker = rule.targetUuid
        var workingText = targetText
        var originalEntry = if (targetText.contains("# BEGIN CUSTOM_IP_SOURCE:$marker")) rule.hostsOriginalEntry else ""
        var scan = ProxyHostsKeyScanner.scan(workingText)
        val managedKeys = scan.keys.filter { it.managed }
        if (managedKeys.any { it.name != rule.hostsDomain }) {
            workingText = ProxyIpTextRewrite.restoreHostsBlock(
                workingText, marker, originalEntry,
            ) ?: return HostsResult(null, unsupported = true)
            originalEntry = ""
            scan = ProxyHostsKeyScanner.scan(workingText)
        }

        val managedTarget = scan.keys.any { it.managed && it.name == rule.hostsDomain }
        val updatedText: String
        if (managedTarget) {
            updatedText = ProxyIpTextRewrite.replaceHostsBlock(
                workingText, marker, entries,
            ) ?: return HostsResult(null, originalEntry, unsupported = true)
        } else {
            val existing = scan.keys.firstOrNull { it.name == rule.hostsDomain }
            if (existing != null) {
                if (!existing.supported || existing.managed) {
                    return HostsResult(null, originalEntry, unsupported = true)
                }
                val takeover = ProxyIpTextRewrite.takeOverHostsEntry(
                    workingText, marker, existing, entries,
                ) ?: return HostsResult(null, originalEntry, unsupported = true)
                updatedText = takeover.text
                originalEntry = takeover.originalEntry
            } else {
                if (!scan.supported && scan.keys.isEmpty()) {
                    return HostsResult(null, originalEntry, unsupported = true)
                }
                updatedText = ProxyIpTextRewrite.replaceHostsBlock(
                    workingText, marker, entries,
                ) ?: return HostsResult(null, originalEntry, unsupported = true)
            }
        }

        val finalScan = ProxyHostsKeyScanner.scan(updatedText)
        if (ProxyHostsKeyScanner.duplicateKeyNames(finalScan).isNotEmpty()) {
            return HostsResult(null, rule.hostsOriginalEntry, duplicate = true)
        }
        return HostsResult(updatedText, originalEntry)
    }

    fun targetCountry(
        nodeName: String,
        manual: Map<String, String>,
        recognized: String?,
        previous: Map<String, String>,
    ): String? = manual[nodeName] ?: recognized ?: previous[nodeName]
}
