package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner

object ProxyHostsKeyScannerTests {
    fun run() {
        testBasicKeysAndFormats()
        testEntryBoundariesAndComments()
        testInlineCollectionsAndUnsupportedForms()
        testLineEndingsAndDuplicates()
        testManagedMarkersBoundEntries()
    }

    private fun testManagedMarkersBoundEntries() {
        val text = "hosts:\\n  prior.example: 192.0.2.1\\n# BEGIN CUSTOM_IP_SOURCE:test\\n  managed.example:\\n    - 192.0.2.2\\n# END CUSTOM_IP_SOURCE:test\\n  after.example: 192.0.2.3\\n"
        val scan = ProxyHostsKeyScanner.scan(text)
        check(scan.keys.map { it.name } == listOf("prior.example", "managed.example", "after.example"), "marker comments stop entry range scanning")
        check(!scan.keys.first().managed && scan.keys[1].managed && !scan.keys.last().managed, "managed state toggles around marker-delimited entry")
        check(scan.keys[1].originalEntry.contains("192.0.2.2") && !scan.keys[1].originalEntry.contains("END CUSTOM"), "managed entry range excludes marker comments")

        val direct = ProxyHostsKeyScanner.scan("hosts:\\n# BEGIN CUSTOM_IP_SOURCE:direct\\n  managed.example:\\n    - 192.0.2.4\\n# END CUSTOM_IP_SOURCE:direct\\n")
        check(direct.keys.single().managed, "markers immediately after hosts header still toggle managed state")
        val ordinary = ProxyHostsKeyScanner.scan("hosts:\\n  ordinary.example:\\n  # ordinary comment\\n    - 192.0.2.5\\n  next.example: 192.0.2.6\\n")
        check(ordinary.keys.first().originalEntry.contains("# ordinary comment") && ordinary.keys.first().originalEntry.contains("192.0.2.5"), "ordinary comments between key and list are retained")
    }

    private fun testBasicKeysAndFormats() {
        val text = "hosts:\n  example.com:\n    - 192.0.2.1\n  'api.example.com': 192.0.2.2 # inline\nrules:\n  - MATCH,DIRECT\n"
        val scan = ProxyHostsKeyScanner.scan(text)
        check(scan.supported && scan.hasHostsSection, "block hosts mapping is supported")
        check(
            scan.keys.map { it.name } == listOf("example.com", "api.example.com"),
            "hosts keys are scanned and quoted keys are unquoted",
        )
        check(scan.keys.all { it.supported && !it.managed }, "ordinary hosts keys are unmanaged and supported")
        check(scan.keys.first().originalEntry.contains("192.0.2.1"), "original hosts entry is retained")
        check(
            scan.keys.last().originalEntry.contains("# inline"),
            "inline comment on the key line is retained",
        )

        val special = ProxyHostsKeyScanner.scan(
            "hosts:\n  +.example.com: 2001:db8::1\n  *.example.com: 2001:db8::2\n",
        )
        check(special.supported && special.keys.map { it.name } == listOf("+.example.com", "*.example.com"),
            "plus and wildcard host keys are treated as ordinary keys")
        check(
            special.keys.all { it.supported && it.originalEntry.contains("2001:db8::") },
            "IPv6 scalar values are supported",
        )
    }

    private fun testEntryBoundariesAndComments() {
        val text = listOf(
            "hosts:",
            "  # section description",
            "  scalar.example: 192.0.2.10",
            "  # trailing comment belongs outside the preceding entry",
            "  nested.example:",
            "  # comment between key and list",
            "    - 192.0.2.11",
            "    - 192.0.2.12",
            "    ",
            "  same-indent.example:",
            "  - 192.0.2.13",
            "  last.example: 192.0.2.14",
            "  # trailing end comment",
            "rules:",
            "  - MATCH,DIRECT",
        ).joinToString("\n", postfix = "\n")
        val scan = ProxyHostsKeyScanner.scan(text)
        check(scan.keys.map { it.name } == listOf(
            "scalar.example", "nested.example", "same-indent.example", "last.example",
        ), "scalar, nested, same-indent list and final hosts entries are scanned")
        val scalar = scan.keys[0]
        check(
            scalar.originalEntry == "  scalar.example: 192.0.2.10\n",
            "trailing comment is excluded from the previous scalar entry",
        )
        val nested = scan.keys[1]
        check(
            nested.originalEntry.contains("  # comment between key and list\n") &&
                nested.originalEntry.contains("    - 192.0.2.12\n"),
            "comments between key and list remain inside the entry",
        )
        check(
            scan.keys[2].originalEntry.contains("  - 192.0.2.13\n"),
            "list item at the same indentation as its key remains in the entry",
        )
        check(
            scan.keys.last().endLine == 12 && !scan.keys.last().originalEntry.contains("trailing end comment"),
            "last content line ends the entry while trailing comments remain outside",
        )
        check(
            scan.keys.last().end <= text.indexOf("  # trailing end comment"),
            "trailing comments are not included in the replacement range",
        )
        check(
            text.substring(scan.keys.last().end).startsWith("  # trailing end comment"),
            "trailing comment begins immediately after the entry replacement range",
        )

        val directList = ProxyHostsKeyScanner.scan("hosts:\n  direct.example:\n  - 192.0.2.20\n")
        check(
            directList.keys.single().originalEntry.contains("  - 192.0.2.20"),
            "a list item directly after its key is included",
        )
        val spacedBlank = ProxyHostsKeyScanner.scan(
            "hosts:\n  blank.example:\n    - 192.0.2.21\n    \n  next.example: 192.0.2.22\n",
        )
        check(
            spacedBlank.keys.first().originalEntry.endsWith("    - 192.0.2.21\n") &&
                !spacedBlank.keys.first().originalEntry.contains("    \n"),
            "whitespace-only trailing blank lines are excluded from the entry",
        )
    }

    private fun testInlineCollectionsAndUnsupportedForms() {
        val inline = ProxyHostsKeyScanner.scan(
            "hosts:\n  inline.example: [192.0.2.30, 192.0.2.31]\n  next.example: 192.0.2.32\n",
        )
        check(inline.supported && inline.keys.first().supported, "single-line inline list is supported")
        check(
            inline.keys.first().originalEntry == "  inline.example: [192.0.2.30, 192.0.2.31]\n",
            "single-line inline list is captured as one complete line",
        )
        check(inline.keys.last().name == "next.example", "key after inline list remains independent")

        val multiline = ProxyHostsKeyScanner.scan(
            "hosts:\n  multiline.example: [192.0.2.40,\n    192.0.2.41]\n",
        )
        check(
            !multiline.supported && multiline.keys.single().let { !it.supported },
            "multi-line inline list is rejected",
        )
        check(
            multiline.keys.single().originalEntry.contains("192.0.2.41"),
            "unsupported multi-line inline list is still fully identified",
        )
        check(
            !ProxyHostsKeyScanner.scan("hosts: {inline.example: 192.0.2.50}\n").supported,
            "inline hosts mapping is rejected",
        )
        check(
            !ProxyHostsKeyScanner.scan("hosts:\n  mapping.example: {address: 192.0.2.51}\n").keys.single().supported,
            "per-key inline mapping is rejected",
        )
        val anchored = ProxyHostsKeyScanner.scan("hosts:\n  alias.example: *shared\n")
        check(!anchored.keys.single().supported, "YAML aliases remain unsupported")
    }

    private fun testLineEndingsAndDuplicates() {
        val crlf = ProxyHostsKeyScanner.scan(
            "hosts:\r\n  crlf.example:\r\n    - 192.0.2.60\r\n  next.example: 192.0.2.61\r\n",
        )
        check(crlf.supported && crlf.keys.size == 2, "CRLF hosts entries are scanned")
        check(
            crlf.keys.first().originalEntry.endsWith("    - 192.0.2.60\r\n"),
            "CRLF entry retains its original line ending",
        )

        val eof = ProxyHostsKeyScanner.scan("hosts:\n  eof.example:\n    - 192.0.2.62")
        check(
            eof.keys.single().end == "hosts:\n  eof.example:\n    - 192.0.2.62".length,
            "last entry at EOF ends exactly at the text boundary",
        )

        val managed = ProxyHostsKeyScanner.scan(
            "hosts:\n# BEGIN CUSTOM_IP_SOURCE:abc\n  example.com:\n    - 192.0.2.70\n# END CUSTOM_IP_SOURCE:abc\n",
        )
        check(managed.keys.single().managed, "managed hosts entries are identified")
        check(
            ProxyHostsKeyScanner.scan("---\nhosts:\n  a.example: 192.0.2.71\n").let { !it.supported },
            "multi-document YAML is rejected",
        )
        val duplicates = ProxyHostsKeyScanner.scan(
            "hosts:\n  duplicate.example: 192.0.2.72\n  duplicate.example: *shared\n",
        )
        check(duplicates.keys.any { !it.supported }, "unsupported-format hosts keys remain visible")
        check(
            ProxyHostsKeyScanner.duplicateKeyNames(duplicates) == setOf("duplicate.example"),
            "duplicate detection includes unsupported-format keys",
        )
    }
}
