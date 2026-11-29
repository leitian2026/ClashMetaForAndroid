package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite

object ProxyIpTextRewriteTests {
    fun run() {
        val original = "mixed-port: 7890\nhosts:\n  old.example: 1.1.1.1\nrules:\n  - MATCH,DIRECT\n"
        val inserted = ProxyIpTextRewrite.replaceHostsBlock(
            original, "rule-1", linkedMapOf("new.example" to listOf("2.2.2.2", "3.3.3.3")),
        )
        check(inserted != null, "managed hosts block inserts into block mapping")
        check(inserted!!.contains("hosts:\n# BEGIN CUSTOM_IP_SOURCE:rule-1"), "managed block stays in hosts section")
        check(inserted.contains("new.example:"), "managed block includes target host")
        check(inserted.contains("old.example: 1.1.1.1"), "unmanaged hosts content is retained")
        check(
            inserted.indexOf("# END CUSTOM_IP_SOURCE:rule-1") < inserted.indexOf("old.example:"),
            "managed block is inserted before existing hosts entries",
        )
        check(inserted.contains("rules:\n"), "following top-level section is retained")

        val replaced = ProxyIpTextRewrite.replaceHostsBlock(
            inserted, "rule-1", linkedMapOf("new.example" to listOf("4.4.4.4")),
        )
        check(replaced != null && replaced.contains("new.example:\n    - 4.4.4.4"), "existing managed block is replaced")

        val noHosts = ProxyIpTextRewrite.replaceHostsBlock(
            "mixed-port: 7890\n", "rule-2", linkedMapOf("a.example" to listOf("8.8.8.8")),
        )
        check(noHosts != null && noHosts.contains("hosts:\n"), "hosts section is created when absent")

        check(
            ProxyIpTextRewrite.replaceHostsBlock("hosts: {a.example: 1.1.1.1}\n", "rule-3", emptyMap()) == null,
            "inline hosts mapping is rejected",
        )

        val takeoverText = "hosts:\n  keep.example:\n    - 9.9.9.9\nrules:\n  - MATCH,DIRECT\n"
        val existingKey = ProxyHostsKeyScanner.scan(takeoverText).keys.single()
        val takeover = ProxyIpTextRewrite.takeOverHostsEntry(
            takeoverText, "rule-4", existingKey, linkedMapOf("keep.example" to listOf("4.4.4.4")),
        )
        check(takeover != null, "existing hosts key can be taken over")
        check(takeover!!.originalEntry.contains("9.9.9.9"), "takeover stores the original entry")
        check(takeover.text.contains("# BEGIN CUSTOM_IP_SOURCE:rule-4"), "takeover marks the managed block")
        val restored = ProxyIpTextRewrite.restoreHostsBlock(
            takeover.text, "rule-4", takeover.originalEntry,
        )
        check(restored == takeoverText, "managed takeover block restores the original entry in place")

        val insertedForRestore = ProxyIpTextRewrite.replaceHostsBlock(
            takeoverText, "rule-5", linkedMapOf("new.example" to listOf("5.5.5.5")),
        )
        val removed = ProxyIpTextRewrite.restoreHostsBlock(insertedForRestore!!, "rule-5", "")
        check(removed != null && !removed.contains("CUSTOM_IP_SOURCE:rule-5"), "inserted managed block is deleted")
        check(!removed!!.contains("new.example"), "deleting inserted block removes its managed key")

    }
}
