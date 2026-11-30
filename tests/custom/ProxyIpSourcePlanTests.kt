package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.service.custom.ProxyIpSourcePlan

object ProxyIpSourcePlanTests {
    fun run() {
        val targetUuid = "target-plan-test"
        val oldHosts = "hosts:\n  old.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"
        val oldKey = ProxyHostsKeyScanner.scan(oldHosts).keys.single()
        val takeover = ProxyIpTextRewrite.takeOverHostsEntry(
            oldHosts, targetUuid, oldKey, linkedMapOf("old.example" to listOf("2.2.2.2")),
        )!!
        val changedKey = ProxyIpSourcePlan.hosts(
            takeover.text,
            rule(targetUuid, "new.example", takeover.originalEntry),
            linkedMapOf("new.example" to listOf("3.3.3.3")),
        )
        check(changedKey.text?.contains("old.example: 1.1.1.1") == true, "changing hosts key restores old original entry")
        check(changedKey.text?.contains("new.example:") == true, "changing hosts key inserts the newly selected key")
        check(changedKey.originalEntry.isEmpty(), "newly inserted key has no original entry backup")

        val manuallyDeleted = "hosts:\n  chosen.example: 9.9.9.9\nrules:\n  - MATCH,DIRECT\n"
        val reTaken = ProxyIpSourcePlan.hosts(
            manuallyDeleted,
            rule(targetUuid, "chosen.example", "  stale.example: 8.8.8.8\n"),
            linkedMapOf("chosen.example" to listOf("4.4.4.4")),
        )
        check(reTaken.text?.contains("# BEGIN CUSTOM_IP_SOURCE:$targetUuid") == true, "missing managed block is recreated")
        check(reTaken.originalEntry.contains("9.9.9.9"), "missing managed block takes over the current file entry")
        check(!reTaken.originalEntry.contains("stale.example"), "missing managed block ignores stale rule backup")

        val laterOriginal = "hosts:\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  old.example:\n    - 2.2.2.2\n# END CUSTOM_IP_SOURCE:$targetUuid\n  later.example: 7.7.7.7\nrules:\n  - MATCH,DIRECT\n"
        val movedKey = ProxyIpSourcePlan.hosts(
            laterOriginal,
            rule(targetUuid, "later.example", ""),
            linkedMapOf("later.example" to listOf("5.5.5.5")),
        )
        check(movedKey.text?.contains("old.example:") == false, "old inserted managed block is removed when changing key")
        check(movedKey.originalEntry.contains("7.7.7.7"), "user entry after managed block is captured as original")

        val unsupported = ProxyIpSourcePlan.hosts(
            "hosts:\n  unsupported.example: *shared\n",
            rule(targetUuid, "unsupported.example", ""),
            linkedMapOf("unsupported.example" to listOf("6.6.6.6")),
        )
        check(unsupported.unsupported && unsupported.text == null, "unsupported hosts key format is not modified")

        val markerCases = listOf(
            "# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n# END CUSTOM_IP_SOURCE:$targetUuid\n" to "duplicate begin",
            "# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n# END CUSTOM_IP_SOURCE:$targetUuid\n# END CUSTOM_IP_SOURCE:$targetUuid\n" to "duplicate end",
            "# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n" to "missing end",
            "# END CUSTOM_IP_SOURCE:$targetUuid\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n" to "end before begin",
        )
        markerCases.forEach { (markers, label) ->
            val result = ProxyIpSourcePlan.hosts("hosts:\n$markers  chosen.example: 1.1.1.1\n", rule(targetUuid, "chosen.example", "saved"), linkedMapOf("chosen.example" to listOf("2.2.2.2")))
            check(result.badMarkers && result.text == null && result.originalEntry == "saved", "$label markers reject without altering backup")
        }
        val restoreHosts = ProxyIpSourcePlan.restore(takeover.text, rule(targetUuid, "old.example", takeover.originalEntry))
        check(restoreHosts.text == oldHosts, "hosts restore puts the original entry back")

        val serverText = "proxies:\\n  - name: \"US node\"\\n    type: ss\\n    server: 2.2.2.2\\n    port: 443\\n"
        val serverRule = ProxyIpSourceRule(
            sourceUuid = "source-plan-test",
            targetUuid = targetUuid,
            mode = ProxyIpSourceRule.Mode.Server,
            originalServers = mapOf("US node" to "1.1.1.1"),
        )
        val restoredServer = ProxyIpSourcePlan.restore(serverText, serverRule)
        check(restoredServer.text?.contains("server: 1.1.1.1") == true, "server restore uses the captured original server")
        check(restoredServer.text?.contains("port: 443") == true, "server restore leaves port unchanged")
        val missingServer = ProxyIpSourcePlan.restore("proxies:\\n  - name: other\\n    server: 2.2.2.2\\n", serverRule)
        check(missingServer.text == null && missingServer.error != null, "server restore rejects missing targets without partial edits")

        val noMarkers = ProxyIpSourcePlan.hosts("hosts:\n  chosen.example: 1.1.1.1\n", rule(targetUuid, "chosen.example", ""), linkedMapOf("chosen.example" to listOf("2.2.2.2")))
        check(!noMarkers.badMarkers && noMarkers.text != null, "zero marker pairs are accepted")
        val onePair = ProxyIpSourcePlan.hosts("hosts:\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  chosen.example: 1.1.1.1\n# END CUSTOM_IP_SOURCE:$targetUuid\n", rule(targetUuid, "chosen.example", ""), linkedMapOf("chosen.example" to listOf("2.2.2.2")))
        check(!onePair.badMarkers && onePair.text != null, "one valid marker pair is accepted")
    }

    private fun rule(targetUuid: String, domain: String, original: String) =
        ProxyIpSourceRule(
            sourceUuid = "source-plan-test",
            targetUuid = targetUuid,
            mode = ProxyIpSourceRule.Mode.Hosts,
            selectedCountries = listOf("US"),
            hostsDomain = domain,
            hostsOriginalEntry = original,
        )
}
