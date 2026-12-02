package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpResultText

object ProxyIpResultTextTests { // #180
    fun run() {
        check(ProxyIpResultText.head(0, true) == "应用完成，IP 无变化", "no change is stated")
        check(ProxyIpResultText.head(2, true) == "应用完成，2 个国家有变化", "hosts mode counts countries")
        check(ProxyIpResultText.head(3, false) == "应用完成，3 个节点有变化", "server mode counts nodes")
        check(ProxyIpResultText.hostsShortage("US", 1) == "US 只有 1 个候选，已写入 1 个", "hosts shortage names candidates and written count")
        check(!ProxyIpResultText.hostsShortage("US", 1).contains("保留原值"), "hosts shortage no longer says the value is kept")
        check(ProxyIpResultText.IP_LITERAL_SKIPPED == "该节点 server 是 IP，hosts 键无意义，已跳过", "IP server skip reason")
        check(ProxyIpResultText.nodeWritten(setOf("US", "JP"), mapOf("JP" to listOf("1.1.1.1", "2.2.2.2"), "US" to listOf("3.3.3.3"))) == "当前写入：JP：1.1.1.1、2.2.2.2；US：3.3.3.3", "node row lists its countries")
        check(ProxyIpResultText.nodeWritten(setOf("DE"), mapOf("JP" to listOf("1.1.1.1"))) == "" && ProxyIpResultText.nodeWritten(emptySet(), mapOf("JP" to listOf("1.1.1.1"))) == "", "nothing written for the node gives no line")
        check(ProxyIpResultText.written(emptyMap()) == "", "nothing written gives no text")
        check(ProxyIpResultText.written(mapOf("JP" to emptyList())) == "", "empty IP lists are skipped")
        check(
            ProxyIpResultText.written(mapOf("JP" to listOf("1.1.1.1", "2.2.2.2"), "US" to listOf("3.3.3.3"))) ==
                "当前写入：\nJP：1.1.1.1、2.2.2.2\nUS：3.3.3.3",
            "written IPs are listed per key",
        )
        val many = (1..25).associate { "K$it" to listOf("1.1.1.$it") }
        val text = ProxyIpResultText.written(many)
        check(text.lines().size == 22 && text.endsWith("…等 25 项"), "long lists are cut at 20 lines")
    }
}
