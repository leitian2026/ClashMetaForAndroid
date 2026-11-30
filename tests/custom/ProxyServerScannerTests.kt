package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.common.custom.ProxyIpTextRewrite

object ProxyServerScannerTests {
    fun run() {
        val flowText = "proxies:\n  - {name: \"[Vless] JP TG:@MiaChatChannel\", server: 18.182.63.120, type: vless}\n"
        val flow = ProxyServerScanner.scan(flowText)
        check(flow.nodes.size == 1, "single-line flow proxy is scanned")
        check(flow.nodes.single().name == "[Vless] JP TG:@MiaChatChannel", "flow name keeps quoted spaces")
        check(flow.nodes.single().server == "18.182.63.120", "flow server scalar is read")
        check(flow.nodes.single().port == null && flow.nodes.single().portStart == -1, "missing flow port is nullable with unavailable offsets")
        val flowPort = ProxyServerScanner.scan("proxies:\n  - {name: flow-port, server: 192.0.2.1, port: \"443\"}\n").nodes.single()
        check(flowPort.port == "443" && flowPort.portStart >= 0 && flowPort.portEnd > flowPort.portStart, "quoted flow port and offsets are read")

        val inheritedFlow = ProxyServerScanner.scan(
            "proxies:\n  - { <<: *p, name: 联通ipv4, server: 联通ipv4, ip-version: ipv4 }\n",
        ).nodes.single()
        check(inheritedFlow.portKeyCount == 0 && inheritedFlow.portInsertStart >= 0, "flow node without a port exposes a safe insertion point")
        check(inheritedFlow.portInsertPrefix == ", port: ", "flow insertion adds a comma and port field")

        val aliasPort = ProxyServerScanner.scan(
            "proxies:\n  - name: alias-port\n    server: example.org\n    port: *shared\n",
        ).nodes.single()
        check(aliasPort.portKeyCount == 1 && aliasPort.port == null, "port alias is present but unreadable")
        val duplicatePort = ProxyServerScanner.scan(
            "proxies:\n  - name: duplicate-port\n    server: example.org\n    port: 443\n    port: 8443\n",
        ).nodes.single()
        check(duplicatePort.portKeyCount == 2, "duplicate port keys are counted without adding another key")

        val block = ProxyServerScanner.scan("proxies:\n  - name: \"东京 01\"\n    type: vless\n    server: 1.2.3.4\n")
        check(block.nodes.singleOrNull()?.name == "东京 01", "block proxy name is read")
        check(block.nodes.singleOrNull()?.server == "1.2.3.4", "block proxy server is read")
        check(block.nodes.single().port == null, "block proxy missing port remains null")
        check(block.nodes.single().portInsertStart >= 0, "block node exposes a safe insertion point")
        check(block.nodes.single().portInsertPrefix == "    port: " && block.nodes.single().portInsertSuffix == "\n", "block insertion preserves field indentation and newline")
        val portBeforeServer = ProxyServerScanner.scan("proxies:\n  - name: port-before\n    port: 2980\n    server: example.org\n").nodes.single()
        check(portBeforeServer.port == "2980" && portBeforeServer.portStart >= 0, "block port before server is scanned")
        val portAfterServer = ProxyServerScanner.scan("proxies:\n  - name: port-after\n    server: example.org\n    port: 443 # comment\n").nodes.single()
        check(portAfterServer.port == "443" && portAfterServer.portEnd > portAfterServer.portStart, "block port after server is scanned with comments")

        val quoted = ProxyServerScanner.scan("proxies:\n  - name: quoted\n    server: \"example.com\"\n")
        check(quoted.nodes.singleOrNull()?.server == "example.com", "quoted server value is unwrapped")

        val domain = ProxyServerScanner.scan("proxies:\n  - name: domain\n    server: edge.example.net\n")
        check(domain.nodes.singleOrNull()?.server == "edge.example.net", "domain server is scanned")

        val tooLong = "  - name: long\n    server: " + "a".repeat(ProxyServerScanner.MAX_LINE)
        val long = ProxyServerScanner.scan("proxies:\n$tooLong\n")
        check(long.nodes.isEmpty() && long.unreadable.isNotEmpty(), "overlong proxy line is reported unreadable")

        check(!ProxyServerScanner.scan("proxy-groups:\n  - name: test\n").hasProxiesSection, "missing proxies section is reported")
        val comments = ProxyServerScanner.scan(
            "proxies:\n  # ignored comment\n  - name: visible\n    # server: ignored.example\n    server: 203.0.113.1 # inline comment\n",
        )
        check(comments.nodes.singleOrNull()?.server == "203.0.113.1", "comment lines and inline comments are ignored")

        val crlfBom = "\uFEFFproxies:\r\n  - name: test\r\n    server: \"1.1.1.1\"\r\n"
        val node = ProxyServerScanner.scan(crlfBom).nodes.single()
        val changed = ProxyIpTextRewrite.replaceServerValues(
            crlfBom,
            listOf(ProxyIpTextRewrite.Replacement(node.serverStart, node.serverEnd, "9.9.9.9")),
        )
        check(
            changed == "\uFEFFproxies:\r\n  - name: test\r\n    server: \"9.9.9.9\"\r\n",
            "CRLF and BOM offsets replace only server value",
        )

        val flowNode = flow.nodes.single()
        val flowChanged = ProxyIpTextRewrite.replaceServerValues(
            flowText,
            listOf(ProxyIpTextRewrite.Replacement(flowNode.serverStart, flowNode.serverEnd, "203.0.113.2")),
        )
        check(
            flowChanged == "proxies:\n  - {name: \"[Vless] JP TG:@MiaChatChannel\", server: 203.0.113.2, type: vless}\n",
            "flow replacement preserves surrounding source text",
        )
    }
}
