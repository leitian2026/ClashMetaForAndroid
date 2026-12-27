package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.ProxyIpPortRewrite

object ProxyIpTextRewriteTests {
    fun run() {
        testManagedBlockInsertionAndFormatting()
        testTakeoverRestoreAndLineEndings()
        testTakeoverAcrossMultipleKeys()
        testProxyPortInsertionAndRewrite()
    }

    private fun testManagedBlockInsertionAndFormatting() {
        val original = "mixed-port: 7890\nhosts:\n  old.example: 192.0.2.1\nrules:\n  - MATCH,DIRECT\n"
        val inserted = ProxyIpTextRewrite.replaceHostsBlock(
            original, "rule-1", linkedMapOf("new.example" to listOf("192.0.2.2", "192.0.2.3")),
        )
        check(inserted != null, "managed hosts block inserts into block mapping")
        check(inserted!!.contains("hosts:\n# BEGIN CUSTOM_IP_SOURCE:rule-1"), "managed block stays in hosts section")
        check(inserted.contains("new.example:"), "managed block includes target host")
        check(inserted.contains("old.example: 192.0.2.1"), "unmanaged hosts content is retained")
        check(
            inserted.indexOf("# END CUSTOM_IP_SOURCE:rule-1\n") < inserted.indexOf("old.example:"),
            "inserted managed block ends on its own line",
        )
        check(inserted.contains("rules:\n"), "following top-level section is retained")

        val replaced = ProxyIpTextRewrite.replaceHostsBlock(
            inserted, "rule-1", linkedMapOf("new.example" to listOf("192.0.2.4")),
        )
        check(
            replaced != null && replaced.contains("new.example:\n    - 192.0.2.4\n"),
            "existing managed block is replaced and keeps its trailing newline",
        )
        check(
            replaced != null && replaced.lineSequence().any { it == "# END CUSTOM_IP_SOURCE:rule-1" },
            "rewritten managed end marker occupies a complete line",
        )

        val oneIp = ProxyIpTextRewrite.replaceHostsBlock(
            original, "one-ip", linkedMapOf("one.example" to listOf("192.0.2.10")),
        )
        check(
            oneIp != null && oneIp.contains("  one.example:\n    - 192.0.2.10\n"),
            "single IP is written on its own list line",
        )

        val threeIps = ProxyIpTextRewrite.replaceHostsBlock(
            original, "three-ips",
            linkedMapOf("three.example" to listOf("192.0.2.11", "192.0.2.12", "192.0.2.13")),
        )
        check(
            threeIps != null &&
                threeIps.contains(
                    "  three.example:\n    - 192.0.2.11\n    - 192.0.2.12\n    - 192.0.2.13\n",
                ) &&
                !threeIps.contains("192.0.2.11,") && !threeIps.contains("192.0.2.12,"),
            "three IPs are written on separate lines without comma joining",
        )

        val noHosts = ProxyIpTextRewrite.replaceHostsBlock(
            "mixed-port: 7890\n", "rule-2", linkedMapOf("a.example" to listOf("192.0.2.20")),
        )
        check(noHosts != null && noHosts.contains("hosts:\n"), "hosts section is created when absent")

        check(
            ProxyIpTextRewrite.replaceHostsBlock("hosts: {a.example: 192.0.2.1}\n", "rule-3", emptyMap()) == null,
            "inline hosts mapping is rejected",
        )
    }

    private fun testTakeoverRestoreAndLineEndings() {
        val takeoverText = "hosts:\n  keep.example:\n    - 192.0.2.30\nrules:\n  - MATCH,DIRECT\n"
        val existingKey = ProxyHostsKeyScanner.scan(takeoverText).keys.single()
        val takeover = ProxyIpTextRewrite.takeOverHostsEntry(
            takeoverText, "rule-4", existingKey, linkedMapOf("keep.example" to listOf("192.0.2.31")),
        )
        check(takeover != null, "existing hosts key can be taken over")
        check(takeover!!.originalEntry.contains("192.0.2.30"), "takeover stores the original entry")
        check(takeover.text.contains("# BEGIN CUSTOM_IP_SOURCE:rule-4"), "takeover marks the managed block")
        check(
            takeover.text.lineSequence().any { it == "# END CUSTOM_IP_SOURCE:rule-4" },
            "taken-over managed end marker occupies a complete line",
        )
        val restored = ProxyIpTextRewrite.restoreHostsBlock(
            takeover.text, "rule-4", takeover.originalEntry,
        )
        check(restored == takeoverText, "managed takeover block restores the original entry byte-for-byte")

        val insertedForRestore = ProxyIpTextRewrite.replaceHostsBlock(
            takeoverText, "rule-5", linkedMapOf("new.example" to listOf("192.0.2.40")),
        )
        val removed = ProxyIpTextRewrite.restoreHostsBlock(insertedForRestore!!, "rule-5", "")
        check(removed != null && !removed.contains("CUSTOM_IP_SOURCE:rule-5"), "inserted managed block is deleted")
        check(!removed!!.contains("new.example"), "deleting inserted block removes its managed key")

        val crlfText = "hosts:\r\n  crlf.example:\r\n    - 192.0.2.50\r\n"
        val crlfKey = ProxyHostsKeyScanner.scan(crlfText).keys.single()
        val crlfTakeover = ProxyIpTextRewrite.takeOverHostsEntry(
            crlfText, "crlf", crlfKey, linkedMapOf("crlf.example" to listOf("192.0.2.51")),
        )
        check(
            crlfTakeover != null && crlfTakeover.text.contains("# END CUSTOM_IP_SOURCE:crlf\r\n"),
            "CRLF takeover retains CRLF after the end marker",
        )
        check(
            crlfTakeover != null &&
                ProxyIpTextRewrite.restoreHostsBlock(crlfTakeover.text, "crlf", crlfTakeover.originalEntry) == crlfText,
            "CRLF takeover restores the original text byte-for-byte",
        )

        val eofText = "hosts:\n  eof.example:\n    - 192.0.2.60"
        val eofKey = ProxyHostsKeyScanner.scan(eofText).keys.single()
        val eofTakeover = ProxyIpTextRewrite.takeOverHostsEntry(
            eofText, "eof", eofKey, linkedMapOf("eof.example" to listOf("192.0.2.61")),
        )
        check(
            eofTakeover != null && !eofTakeover.text.endsWith("\n") &&
                eofTakeover.text.lineSequence().last() == "# END CUSTOM_IP_SOURCE:eof",
            "replacement at EOF does not invent a trailing newline",
        )
        check(
            eofTakeover != null &&
                ProxyIpTextRewrite.restoreHostsBlock(eofTakeover.text, "eof", eofTakeover.originalEntry) == eofText,
            "EOF takeover restores the original text byte-for-byte",
        )
    }

    private fun testTakeoverAcrossMultipleKeys() {
        val sample = listOf(
            "hosts:",
            "  # description",
            "  alpha.example: 192.0.2.70",
            "  ",
            "  beta.example:",
            "  # inline entry comment",
            "    - 192.0.2.71",
            "    - 192.0.2.72",
            "  ",
            "  gamma.example:",
            "  # inline entry comment",
            "    - 192.0.2.73",
            "    - 192.0.2.74",
            "  delta.example:",
            "  # inline entry comment",
            "    - 192.0.2.75",
        ).joinToString("\n", postfix = "\n")
        val sampleIps = linkedMapOf(
            "beta.example" to listOf("192.0.2.71", "192.0.2.72"),
            "gamma.example" to listOf("192.0.2.73", "192.0.2.74"),
            "delta.example" to listOf("192.0.2.75"),
        )
        sampleIps.forEach { (name, oldIps) ->
            val key = ProxyHostsKeyScanner.scan(sample).keys.single { it.name == name && !it.managed }
            val marker = "sample-${name.substringBefore('.')}"
            val replacementIps = listOf("198.51.100.10", "198.51.100.11", "198.51.100.12")
            val result = ProxyIpTextRewrite.takeOverHostsEntry(
                sample, marker, key, linkedMapOf(name to replacementIps),
            )
            check(result != null, "$name is taken over from a shared hosts structure")
            if (result != null) {
                val markerEnd = "# END CUSTOM_IP_SOURCE:$marker"
                val blockStart = result.text.indexOf("# BEGIN CUSTOM_IP_SOURCE:$marker")
                val blockEnd = result.text.indexOf(markerEnd)
                val block = if (blockStart >= 0 && blockEnd >= blockStart) {
                    result.text.substring(blockStart, blockEnd + markerEnd.length)
                } else ""
                val outside = if (blockStart >= 0 && blockEnd >= blockStart) {
                    result.text.removeRange(blockStart, blockEnd + markerEnd.length)
                } else result.text
                check(
                    result.text.lineSequence().count { it.trim() == "$name:" } == 1,
                    "$name remains exactly once after takeover",
                )
                check(
                    result.text.lineSequence().any { it == markerEnd },
                    "$name takeover keeps the end marker on its own line",
                )
                check(
                    oldIps.none { old -> outside.lineSequence().any { it.trim() == "- $old" } },
                    "$name original IPs are removed from outside the managed block",
                )
                check(
                    replacementIps.all { ip -> block.lineSequence().any { it.trim() == "- $ip" } } &&
                        block.lineSequence().none { it.contains(", ") },
                    "$name replacement IPs are independent list items",
                )
                val restoredSample = ProxyIpTextRewrite.restoreHostsBlock(
                    result.text, marker, result.originalEntry,
                )
                check(restoredSample == sample, "$name takeover restores the full input byte-for-byte")
            }
        }
    }
    private fun testProxyPortInsertionAndRewrite() {
        val flowText = "proxies:\n  - { <<: *p, name: 联通ipv4, server: 联通ipv4, ip-version: ipv4 }\n"
        val flowNode = ProxyServerScanner.scan(flowText).nodes.single()
        val flow = ProxyIpPortRewrite.apply(flowText, listOf(flowNode), mapOf("联通ipv4" to "443"))
        check(
            flow.text == "proxies:\n  - { <<: *p, name: 联通ipv4, server: 联通ipv4, ip-version: ipv4, port: 443 }\n",
            "missing flow port is inserted into only the target node",
        )
        check(flow.changes.singleOrNull() == "联通ipv4: 补写 port 443", "flow insertion reports the added port")

        val blockText = "proxies:\r\n  - name: block\r\n    server: example.org\r\n    type: vless\r\n    # trailing comment\r\n"
        val blockNode = ProxyServerScanner.scan(blockText).nodes.single()
        val block = ProxyIpPortRewrite.apply(blockText, listOf(blockNode), mapOf("block" to "8443"))
        check(
            block.text == "proxies:\r\n  - name: block\r\n    server: example.org\r\n    type: vless\r\n    port: 8443\r\n    # trailing comment\r\n",
            "block port is inserted after the last field and before trailing comments with CRLF preserved",
        )

        val eofText = "proxies:\n  - name: eof\n    server: example.org"
        val eofNode = ProxyServerScanner.scan(eofText).nodes.single()
        val eof = ProxyIpPortRewrite.apply(eofText, listOf(eofNode), mapOf("eof" to "2053"))
        check(eof.text == "$eofText\n    port: 2053", "block insertion at EOF adds one matching indentation line")

        val existingText = "proxies:\n  - {name: existing, server: example.org, port: 443}\n"
        val existingNode = ProxyServerScanner.scan(existingText).nodes.single()
        val rewritten = ProxyIpPortRewrite.apply(existingText, listOf(existingNode), mapOf("existing" to "8443"))
        check(
            rewritten.text == "proxies:\n  - {name: existing, server: example.org, port: 8443}\n",
            "existing numeric flow port is rewritten in place",
        )
        val rewrittenNode = ProxyServerScanner.scan(rewritten.text!!).nodes.single()
        val repeated = ProxyIpPortRewrite.apply(rewritten.text, listOf(rewrittenNode), mapOf("existing" to "8443"))
        check(repeated.text == rewritten.text && repeated.changes.isEmpty(), "port rewrite is idempotent")

        val aliasText = "proxies:\n  - name: alias\n    server: example.org\n    port: *shared\n"
        val alias = ProxyIpPortRewrite.apply(
            aliasText, ProxyServerScanner.scan(aliasText).nodes, mapOf("alias" to "443"),
        )
        check(alias.text == null && alias.error?.contains("alias") == true, "unreadable port alias is refused without adding a duplicate")

        val duplicateText = "proxies:\n  - name: duplicate\n    server: example.org\n    port: 443\n    port: 8443\n"
        val duplicate = ProxyIpPortRewrite.apply(
            duplicateText, ProxyServerScanner.scan(duplicateText).nodes, mapOf("duplicate" to "2053"),
        )
        check(duplicate.text == null && duplicate.error?.contains("重复") == true, "duplicate port keys are refused")

        val managed = ProxyIpTextRewrite.replaceHostsBlock(
            block.text!!, "restore-port", linkedMapOf("keep.example" to listOf("192.0.2.1")),
        )!!
        val restored = ProxyIpTextRewrite.restoreHostsBlock(managed, "restore-port", "")
        check(restored?.contains("port: 8443") == true, "restoring managed hosts content keeps the inserted node port")

        val noTargets = ProxyIpPortRewrite.apply(flowText, emptyList(), emptyMap())
        check(noTargets.text == flowText && noTargets.error == null, "no readable target nodes is a note-only no-op")

        val marked = "hosts:\r\n# BEGIN CUSTOM_IP_SOURCE:a\r\n  k: 192.0.2.1\r\n  # END CUSTOM_IP_SOURCE:a\r\n# END CUSTOM_IP_SOURCE:b\r\n# keep\r\n"
        check(
            ProxyIpTextRewrite.removeAllMarkerLines(marked) == "hosts:\r\n  k: 192.0.2.1\r\n# keep\r\n",
            "all marker lines of every rule are removed, everything else stays",
        )
    }

}
