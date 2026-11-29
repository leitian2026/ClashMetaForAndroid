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

        val oneIp = ProxyIpTextRewrite.replaceHostsBlock(
            original, "one-ip", linkedMapOf("one.example" to listOf("1.1.1.1")),
        )
        check(
            oneIp != null && oneIp.contains("  one.example:\n    - 1.1.1.1\n"),
            "single IP is written on its own list line",
        )

        val threeIps = ProxyIpTextRewrite.replaceHostsBlock(
            original, "three-ips",
            linkedMapOf("three.example" to listOf("2.2.2.2", "3.3.3.3", "4.4.4.4")),
        )
        check(
            threeIps != null &&
                threeIps.contains("  three.example:\n    - 2.2.2.2\n    - 3.3.3.3\n    - 4.4.4.4\n") &&
                !threeIps.contains("2.2.2.2,") && !threeIps.contains("3.3.3.3,"),
            "three IPs are written on three separate lines without comma joining",
        )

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

        val realHosts = listOf(
            "hosts:",
            "  # 自建 DoH 域名 IP 映射",
            "  ww.anmolking.eu.org: 162.159.153.2",
            "  www.anmolking.eu.org: 108.162.198.171",
            "  ",
            "  联通ipv4:",
            "  # 节点 IPv4 域名 IP 映射",
            "    - 38.148.253.137",
            "    - 95.169.13.108",
            "    - 38.148.253.44",
            "  ",
            "  移动ipv4:",
            "  # 节点 IPv4 域名 IP 映射",
            "    - 104.16.4.14",
            "    - 23.227.38.65",
            "  电信ipv4:",
            "  # 节点 IPv4 域名 IP 映射",
            "    - 108.162.198.171",
            "    - 172.64.52.133",
            "    ",
            "  ipv4-2:",
            "    # 节点 IPv4-2 域名 IP 映射",
            "    - 104.21.42.190",
            "    - 172.64.147.78",
        ).joinToString("\n", postfix = "\n")
        val originalIps = linkedMapOf(
            "联通ipv4" to listOf("38.148.253.137", "95.169.13.108", "38.148.253.44"),
            "移动ipv4" to listOf("104.16.4.14", "23.227.38.65"),
            "电信ipv4" to listOf("108.162.198.171", "172.64.52.133"),
        )
        originalIps.forEach { (name, oldIps) ->
            val key = ProxyHostsKeyScanner.scan(realHosts).keys.single { it.name == name && !it.managed }
            val marker = "real-$name"
            val newIps = listOf("203.0.113.10", "203.0.113.11")
            val result = ProxyIpTextRewrite.takeOverHostsEntry(
                realHosts, marker, key, linkedMapOf(name to newIps),
            )
            check(result != null, "$name can be taken over from the real hosts structure")
            if (result != null) {
                val begin = "# BEGIN CUSTOM_IP_SOURCE:$marker"
                val end = "# END CUSTOM_IP_SOURCE:$marker"
                val beginIndex = result.text.indexOf(begin)
                val endIndex = result.text.indexOf(end)
                val hasBlock = beginIndex >= 0 && endIndex > beginIndex
                val block = if (hasBlock) result.text.substring(beginIndex, endIndex + end.length) else ""
                val outside = if (hasBlock) result.text.removeRange(beginIndex, endIndex + end.length) else result.text
                val allKeysAppearOnce = originalIps.keys.all { expected ->
                    result.text.lineSequence().count { it.trim() == "$expected:" } == 1
                }
                val oldListItemsRemoved = oldIps.none { old ->
                    result.text.lineSequence().any { it.trim() == "- $old" }
                }
                val otherIpsRemainOutside = originalIps.filterKeys { it != name }.values.flatten().all { ip ->
                    outside.lineSequence().any { it.trim() == "- $ip" } &&
                        block.lineSequence().none { it.trim() == "- $ip" }
                }
                val newIpsAreSeparateLines = newIps.all { ip ->
                    block.lineSequence().any { it.trim() == "- $ip" }
                } && block.lineSequence().none { it.contains(", ") }
                if (!hasBlock || !allKeysAppearOnce || !oldListItemsRemoved ||
                    !otherIpsRemainOutside || !newIpsAreSeparateLines
                ) {
                    System.err.println("TAKEOVER INPUT [$name]:\n$realHosts")
                    System.err.println("TAKEOVER OUTPUT [$name]:\n${result.text}")
                }
                check(hasBlock, "$name takeover output contains its managed block")
                check(allKeysAppearOnce, "$name takeover preserves each original key exactly once")
                check(oldListItemsRemoved, "$name takeover removes old IP list items")
                check(otherIpsRemainOutside, "$name takeover keeps other keys' IPs outside its managed block")
                check(newIpsAreSeparateLines, "$name takeover writes only separate IP list items")
            }
        }

    }
}
