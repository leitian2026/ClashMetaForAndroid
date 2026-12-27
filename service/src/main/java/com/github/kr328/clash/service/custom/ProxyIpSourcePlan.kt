package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.common.custom.ProxyServerScanner

/** Small plan helpers kept outside the subscription-update applier. */
internal object ProxyIpSourcePlan {
    data class HostsResult(
        val text: String?,
        val originalEntry: String = "",
        val unsupported: Boolean = false,
        val duplicate: Boolean = false,
        val repaired: Boolean = false,
    )

    fun hosts(
        targetText: String,
        rule: ProxyIpSourceRule,
        entries: Map<String, List<String>>,
    ): HostsResult {
        val first = hostsOnce(targetText, rule, entries, dropMarkers = false)
        // CUSTOM #180: an intact marker pair can split a key's lines in two (an old config put back with another indent), which reads as
        // a duplicate key. Only then the two marker lines are deleted (the entries between them stay) and the plan is made once more.
        if (!first.duplicate || !markersIntact(targetText, rule.targetUuid)) return first
        val second = hostsOnce(targetText, rule, entries, dropMarkers = true)
        return if (second.text != null) second else first
    }

    private fun hostsOnce(
        targetText: String,
        rule: ProxyIpSourceRule,
        entries: Map<String, List<String>>,
        dropMarkers: Boolean,
    ): HostsResult {
        val marker = rule.targetUuid
        val beginMarker = "# BEGIN CUSTOM_IP_SOURCE:$marker"
        // CUSTOM #180: left-over or half markers (an old config put back, a pair cut in two) are deleted here instead of asking for a manual clean-up
        // CUSTOM #180: markers of another id (a config copied or merged from elsewhere) would count as managed here but never be
        // found when writing, so the key got inserted twice; only those marker lines are deleted, the entries stay
        val own = dropForeignMarkers(targetText, marker)
        val ownBroken = dropMarkers || markersBroken(own, marker)
        val repaired = ownBroken || own != targetText
        var workingText = if (ownBroken) ProxyIpTextRewrite.removeMarkerLines(own, marker) else own
        var originalEntry = if (workingText.contains(beginMarker)) rule.hostsOriginalEntry else ""
        var scan = ProxyHostsKeyScanner.scan(workingText)
        val managedKeys = scan.keys.filter { it.managed }
        if (managedKeys.any { it.name != rule.hostsDomain }) {
            workingText = ProxyIpTextRewrite.restoreHostsBlock(
                workingText, marker, entryToPutBack(originalEntry, managedKeys),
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
        return HostsResult(updatedText, originalEntry, repaired = repaired)
    }

    /** CUSTOM #180: [text] without the BEGIN / END lines that carry another id than [marker]. */
    private fun dropForeignMarkers(text: String, marker: String): String {
        if ("CUSTOM_IP_SOURCE:" !in text) return text
        val prefixes = listOf("# BEGIN CUSTOM_IP_SOURCE:", "# END CUSTOM_IP_SOURCE:")
        val foreign = text.lineSequence().map { it.trim() }.mapNotNull { line ->
            prefixes.firstOrNull { line.startsWith(it) }?.let { line.removePrefix(it) }
        }.filter { it != marker }.toSet()
        return foreign.fold(text) { current, id -> ProxyIpTextRewrite.removeMarkerLines(current, id) }
    }

    /** CUSTOM #180: true when [text] holds exactly one BEGIN followed by one END of this rule. */
    private fun markersIntact(text: String, marker: String): Boolean =
        text.contains("# BEGIN CUSTOM_IP_SOURCE:$marker") && !markersBroken(text, marker)

    /** True when this rule's markers in [text] are not exactly one BEGIN followed by one END (none at all is fine). */
    private fun markersBroken(text: String, marker: String): Boolean {
        val begin = "# BEGIN CUSTOM_IP_SOURCE:$marker"
        val end = "# END CUSTOM_IP_SOURCE:$marker"
        if (!text.contains(begin) && !text.contains(end)) return false
        var begins = 0
        var ends = 0
        var beginLine = -1
        var endLine = -1
        text.lineSequence().forEachIndexed { index, line ->
            if (line.trim() == begin) {
                begins++
                if (beginLine < 0) beginLine = index
            } else if (line.trim() == end) {
                ends++
                if (endLine < 0) endLine = index
            }
        }
        return !(begins == 0 && ends == 0) && !(begins == 1 && ends == 1 && beginLine < endLine)
    }

    /**
     * CUSTOM #180: what takes the place of the managed block. The saved original entry is put back only when it is the entry
     * of the key the block holds. After an old config was put back it can belong to another key, and inserting it would
     * make that key twice (the run then failed on "duplicate hosts key" for good); the block's own keys and IPs stay as
     * ordinary entries instead. Nothing saved (the key was inserted by the rule) removes the block as before.
     */
    private fun entryToPutBack(original: String, blockKeys: List<ProxyHostsKeyScanner.Key>): String {
        if (original.isBlank()) return original
        val key = ProxyHostsKeyScanner.scan("hosts:\n$original").keys.firstOrNull()?.name
        return if (key != null && blockKeys.any { it.name == key }) original else blockKeys.joinToString("") { it.originalEntry }
    }

    data class RestoreResult(val text: String?, val error: String? = null)

    /** Restores only values previously managed by this rule; hosts port edits are intentionally retained. */
    fun restore(targetText: String, rule: ProxyIpSourceRule): RestoreResult {
        return when (rule.mode) {
            ProxyIpSourceRule.Mode.Hosts -> {
                val begin = "# BEGIN CUSTOM_IP_SOURCE:${rule.targetUuid}"
                val end = "# END CUSTOM_IP_SOURCE:${rule.targetUuid}"
                val lines = targetText.lineSequence().map { it.trim() }.toList()
                val blockKeys = ProxyHostsKeyScanner.scan(targetText).keys.filter { it.managed }
                val begins = lines.count { it == begin }
                val ends = lines.count { it == end }
                if (begins == 0 && ends == 0) RestoreResult(targetText)
                else if (begins != 1 || ends != 1 || lines.indexOf(begin) >= lines.indexOf(end)) {
                    RestoreResult(ProxyIpTextRewrite.removeMarkerLines(targetText, rule.targetUuid)) // CUSTOM #180: broken markers are only deleted
                } else {
                    ProxyIpTextRewrite.restoreHostsBlock(
                        targetText, rule.targetUuid, entryToPutBack(rule.hostsOriginalEntry, blockKeys),
                    )?.let(::RestoreResult) ?: RestoreResult(null, "hosts 来源块无法还原")
                }
            }
            ProxyIpSourceRule.Mode.Server -> {
                if (rule.originalServers.isEmpty()) return RestoreResult(targetText)
                val nodes = ProxyServerScanner.scan(targetText).nodes
                val replacements = ArrayList<ProxyIpTextRewrite.Replacement>()
                rule.originalServers.forEach { (name, original) ->
                    val matches = nodes.filter { it.name == name }
                    if (matches.size != 1) return RestoreResult(null, "目标节点 $name 不存在或名称重复，无法安全还原")
                    val node = matches.single()
                    if (node.server != original) {
                        replacements += ProxyIpTextRewrite.Replacement(node.serverStart, node.serverEnd, original)
                    }
                }
                ProxyIpTextRewrite.replaceServerValues(targetText, replacements)
                    ?.let(::RestoreResult) ?: RestoreResult(null, "目标 server 文本位置无效，无法还原")
            }
        }
    }

    fun targetCountry(
        nodeName: String,
        manual: Map<String, String>,
        recognized: String?,
        previous: Map<String, String>,
    ): String? = manual[nodeName] ?: recognized ?: previous[nodeName]
}
