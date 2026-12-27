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
            val keys = result.text?.let { ProxyHostsKeyScanner.scan(it).keys }
            check(result.repaired && !result.duplicate && !result.unsupported && keys?.singleOrNull()?.let { it.name == "chosen.example" && it.managed } == true, "$label markers are deleted and the run goes on with one fresh block")
            check(result.text?.lineSequence()?.count { it.contains("CUSTOM_IP_SOURCE:$targetUuid") } == 2 && result.originalEntry != "saved", "$label leaves exactly one marker pair and drops the stale saved entry")
        }
        val restoreHosts = ProxyIpSourcePlan.restore(takeover.text, rule(targetUuid, "old.example", takeover.originalEntry))
        check(restoreHosts.text == oldHosts, "hosts restore puts the original entry back")

        val serverText = "proxies:\n  - name: \"US node\"\n    type: ss\n    server: 2.2.2.2\n    port: 443\n"
        val serverRule = ProxyIpSourceRule(
            sourceUuid = "source-plan-test",
            targetUuid = targetUuid,
            mode = ProxyIpSourceRule.Mode.Server,
            originalServers = mapOf("US node" to "1.1.1.1"),
        )
        val restoredServer = ProxyIpSourcePlan.restore(serverText, serverRule)
        check(restoredServer.text?.contains("server: 1.1.1.1") == true, "server restore uses the captured original server")
        check(restoredServer.text?.contains("port: 443") == true, "server restore leaves port unchanged")
        val missingServer = ProxyIpSourcePlan.restore("proxies:\n  - name: other\n    server: 2.2.2.2\n", serverRule)
        check(missingServer.text == null && missingServer.error != null, "server restore rejects missing targets without partial edits")

        val noMarkers = ProxyIpSourcePlan.hosts("hosts:\n  chosen.example: 1.1.1.1\n", rule(targetUuid, "chosen.example", ""), linkedMapOf("chosen.example" to listOf("2.2.2.2")))
        check(!noMarkers.repaired && noMarkers.text != null, "zero marker pairs are accepted")
        val onePair = ProxyIpSourcePlan.hosts("hosts:\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  chosen.example: 1.1.1.1\n# END CUSTOM_IP_SOURCE:$targetUuid\n", rule(targetUuid, "chosen.example", ""), linkedMapOf("chosen.example" to listOf("2.2.2.2")))
        check(!onePair.repaired && onePair.text != null, "one valid marker pair is accepted")

        // #180: two stale pairs one after the other (END, BEGIN side by side) used to stop every run until they were deleted by hand
        val twoPairs = "hosts:\n  a.example: 1.1.1.1\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  b.example:\n    - 2.2.2.2\n# END CUSTOM_IP_SOURCE:$targetUuid\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  c.example:\n    - 3.3.3.3\n# END CUSTOM_IP_SOURCE:$targetUuid\n"
        val cleaned = ProxyIpSourcePlan.hosts(twoPairs, rule(targetUuid, "c.example", "saved"), linkedMapOf("c.example" to listOf("4.4.4.4")))
        val cleanedKeys = cleaned.text?.let { ProxyHostsKeyScanner.scan(it) }
        check(cleaned.repaired && !cleaned.duplicate && cleanedKeys != null, "two stale marker pairs are cleaned and the run goes on")
        check(cleanedKeys?.keys?.map { it.name to it.managed }?.sortedBy { it.first } == listOf("a.example" to false, "b.example" to false, "c.example" to true), "the old block keys become plain entries and the chosen key gets the one block")
        check(cleaned.text?.contains("  b.example:\n    - 2.2.2.2\n") == true && cleaned.text?.contains("4.4.4.4") == true, "cleaning keeps the old entries and writes the new IPs")
        val restoredPairs = ProxyIpSourcePlan.restore(twoPairs, rule(targetUuid, "c.example", "saved"))
        check(restoredPairs.text == "hosts:\n  a.example: 1.1.1.1\n  b.example:\n    - 2.2.2.2\n  c.example:\n    - 3.3.3.3\n", "restore with broken markers deletes them and keeps every entry")
        val crlf = "hosts:\r\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\r\n  x.example: 1.1.1.1\r\n"
        check(com.github.kr328.clash.common.custom.ProxyIpTextRewrite.removeMarkerLines(crlf, targetUuid) == "hosts:\r\n  x.example: 1.1.1.1\r\n", "removing marker lines keeps the other lines and their line endings")

        // #180: an old config put back leaves the block on b.example while the saved original entry is a.example's
        val staleBlock = "hosts:\n  a.example: 1.1.1.1\n# BEGIN CUSTOM_IP_SOURCE:$targetUuid\n  b.example:\n    - 2.2.2.2\n# END CUSTOM_IP_SOURCE:$targetUuid\n"
        val staleRule = rule(targetUuid, "a.example", "  a.example: 1.1.1.1\n")
        val moved = ProxyIpSourcePlan.hosts(staleBlock, staleRule, linkedMapOf("a.example" to listOf("3.3.3.3")))
        val movedKeys = moved.text?.let { ProxyHostsKeyScanner.scan(it) }
        check(!moved.duplicate && moved.text != null && movedKeys != null, "a saved entry of another key does not make a duplicate key")
        check(movedKeys?.keys?.map { it.name to it.managed }?.sortedBy { it.first } == listOf("a.example" to true, "b.example" to false), "the block moves to the chosen key and the old block key stays as a plain entry")
        check(moved.text?.contains("  b.example:\n    - 2.2.2.2\n") == true && moved.originalEntry.contains("1.1.1.1"), "the old block key keeps its IPs and the chosen key's own entry is captured")
        val stalePlain = ProxyIpSourcePlan.restore(staleBlock, staleRule)
        check(stalePlain.text == "hosts:\n  a.example: 1.1.1.1\n  b.example:\n    - 2.2.2.2\n", "restore with a saved entry of another key keeps the block keys instead of inserting it twice")
        val sameKey = ProxyIpSourcePlan.restore(staleBlock, rule(targetUuid, "b.example", "  b.example: 9.9.9.9\n"))
        check(sameKey.text == "hosts:\n  a.example: 1.1.1.1\n  b.example: 9.9.9.9\n", "restore with the block's own saved entry still puts it back")

        // #180: an intact pair splits a key's lines (the second copy has another indent), which read as a duplicate; deleting only the two marker lines fixes it
        val begin = "# BEGIN CUSTOM_IP_SOURCE:$targetUuid"
        val end = "# END CUSTOM_IP_SOURCE:$targetUuid"
        val chosen = linkedMapOf("x.example" to listOf("9.9.9.9"))
        val splitText = "hosts:\n$begin\n  x.example: 1.1.1.1\n$end\n    x.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"
        val split = ProxyIpSourcePlan.hosts(splitText, rule(targetUuid, "x.example", ""), chosen)
        val splitKeys = split.text?.let { ProxyHostsKeyScanner.scan(it).keys }
        check(split.text != null && !split.duplicate && split.repaired, "a duplicate caused by an intact pair is retried once without the markers")
        check(splitKeys?.singleOrNull()?.let { it.name == "x.example" && it.managed } == true && split.text?.contains("9.9.9.9") == true, "the retry leaves one key inside one fresh marker pair with the new IPs")
        check(split.text?.lineSequence()?.count { it.contains("CUSTOM_IP_SOURCE:$targetUuid") } == 2 && split.text?.contains("rules:\n  - MATCH,DIRECT\n") == true, "the retry leaves exactly one marker pair and the rest of the file")
        // two real copies of one key stay an error: nothing is written
        val realDuplicate = "hosts:\n  x.example: 1.1.1.1\n$begin\n  x.example:\n    - 2.2.2.2\n$end\n"
        val stillDuplicate = ProxyIpSourcePlan.hosts(realDuplicate, rule(targetUuid, "x.example", ""), chosen)
        check(stillDuplicate.duplicate && stillDuplicate.text == null && !stillDuplicate.repaired, "a real duplicate key is still refused after the retry")
        // no duplicate: the first plan is used as it is
        val plain = ProxyIpSourcePlan.hosts("hosts:\n$begin\n  x.example:\n    - 2.2.2.2\n$end\n", rule(targetUuid, "x.example", ""), chosen)
        check(plain.text != null && !plain.duplicate && !plain.repaired, "a plan without a duplicate does not take the retry")

        // #180: a block copied from another config carries that config's id; it used to get the key inserted a second time
        val foreignText = "hosts:\n# BEGIN CUSTOM_IP_SOURCE:other-id\n  x.example:\n    - 2.2.2.2\n# END CUSTOM_IP_SOURCE:other-id\n"
        val foreign = ProxyIpSourcePlan.hosts(foreignText, rule(targetUuid, "x.example", ""), chosen)
        val foreignKeys = foreign.text?.let { ProxyHostsKeyScanner.scan(it).keys }
        check(foreign.repaired && !foreign.duplicate && foreignKeys?.singleOrNull()?.let { it.name == "x.example" && it.managed } == true, "a block with another id is taken over instead of doubled")
        check(foreign.text?.contains("other-id") == false && foreign.originalEntry.contains("2.2.2.2"), "the other id's markers are gone and the entry is captured as original")
        val otherKey = ProxyIpSourcePlan.hosts(foreignText, rule(targetUuid, "y.example", ""), linkedMapOf("y.example" to listOf("9.9.9.9")))
        check(otherKey.text?.contains("  x.example:\n    - 2.2.2.2\n") == true && otherKey.text?.contains("other-id") == false, "another key in a block with another id stays as a plain entry")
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
