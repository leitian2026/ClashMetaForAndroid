package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner

object ProxyHostsKeyScannerTests {
    fun run() {
        val text = "hosts:\n  example.com:\n    - 1.1.1.1\n  'api.example.com': 2.2.2.2\nrules:\n  - MATCH,DIRECT\n"
        val scan = ProxyHostsKeyScanner.scan(text)
        check(scan.supported && scan.hasHostsSection, "block hosts mapping is supported")
        check(scan.keys.map { it.name } == listOf("example.com", "api.example.com"), "hosts keys are scanned and unquoted")
        check(scan.keys.all { it.supported && !it.managed }, "ordinary hosts keys are unmanaged and supported")
        check(scan.keys.first().originalEntry.contains("1.1.1.1"), "original hosts entry is retained")
        check(ProxyHostsKeyScanner.scan("hosts: {example.com: 1.1.1.1}\n").let { !it.supported }, "inline hosts mapping is rejected")
        val managed = ProxyHostsKeyScanner.scan(
            "hosts:\n# BEGIN CUSTOM_IP_SOURCE:abc\n  example.com:\n    - 1.1.1.1\n# END CUSTOM_IP_SOURCE:abc\n",
        )
        check(managed.keys.single().managed, "managed hosts entries are identified")
        check(ProxyHostsKeyScanner.scan("---\nhosts:\n  a.example: 1.1.1.1\n").let { !it.supported }, "multi-document YAML is rejected")
        val duplicates = ProxyHostsKeyScanner.scan(
            "hosts:\n  duplicate.example: 1.1.1.1\n  duplicate.example: *shared\n",
        )
        check(duplicates.keys.any { !it.supported }, "unsupported-format hosts keys remain visible")
        check(
            ProxyHostsKeyScanner.duplicateKeyNames(duplicates) == setOf("duplicate.example"),
            "duplicate detection includes unsupported-format keys",
        )
    }
}
