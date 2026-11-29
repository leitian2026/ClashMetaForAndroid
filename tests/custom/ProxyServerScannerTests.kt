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

        val block = ProxyServerScanner.scan("proxies:\n  - name: \"东京 01\"\n    type: vless\n    server: 1.2.3.4\n")
        check(block.nodes.singleOrNull()?.name == "东京 01", "block proxy name is read")
        check(block.nodes.singleOrNull()?.server == "1.2.3.4", "block proxy server is read")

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
