package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.service.custom.ProxyIpNetworkState
import com.github.kr328.clash.service.custom.ProxyIpResolveCache
import com.github.kr328.clash.service.custom.ProxyIpResolveSnapshot
import com.github.kr328.clash.service.custom.ProxyIpSourceFingerprint

object ProxyIpResolveKeepTests { // #180: saved resolve cache, node-list fingerprint, network state
    private fun yaml(vararg nodes: Triple<String, String, String>): String =
        "proxies:\n" + nodes.joinToString("") { "  - name: ${it.first}\n    server: ${it.second}\n    port: ${it.third}\n" }

    private fun fp(text: String) = ProxyIpSourceFingerprint.of(ProxyServerScanner.scan(text))

    fun run() {
        // saved text
        val saved = listOf(
            ProxyIpResolveCache.Saved("u1", 10L, 100L, "abc", 5L, linkedMapOf("a.example" to listOf("1.1.1.1", "2.2.2.2"), "b.example" to listOf("3.3.3.3"))),
            ProxyIpResolveCache.Saved("u2", 20L, 200L, "", 6L, emptyMap()),
        )
        val back = ProxyIpResolveSnapshot.decode(ProxyIpResolveSnapshot.encode(saved))
        check(back.size == 2, "both sources survive the text form")
        check(back[0].sourceKey == "u1" && back[0].modified == 10L && back[0].length == 100L && back[0].fingerprint == "abc" && back[0].createdAt == 5L, "stamp, fingerprint and time survive")
        check(back[0].ips == saved[0].ips, "domains and IPs survive in order")
        check(back[1].sourceKey == "u2" && back[1].fingerprint.isEmpty() && back[1].ips.isEmpty(), "a source without IPs and with an empty fingerprint survives")
        check(ProxyIpResolveSnapshot.decode("").isEmpty() && ProxyIpResolveSnapshot.decode("other\nS\tu\t1\t2\tf\t3\n").isEmpty(), "a missing or wrong header restores nothing")
        val damaged = "ipresolve1\nD\torphan.example\t1.1.1.1\nS\tu1\tx\t100\tabc\t5\nS\tu3\t1\t2\tf\t3\nD\ta.example\t\nD\tb.example\t4.4.4.4,5.5.5.5\nnonsense\nS\tshort\n"
        val kept = ProxyIpResolveSnapshot.decode(damaged)
        check(kept.size == 1 && kept[0].sourceKey == "u3", "a damaged source line and a line before any source are skipped")
        check(kept[0].ips == mapOf("b.example" to listOf("4.4.4.4", "5.5.5.5")), "a domain line without IPs is skipped, the others are read")
        check(ProxyIpResolveSnapshot.decode(ProxyIpResolveSnapshot.encode(emptyList())).isEmpty(), "an empty list is an empty file")

        // fingerprint
        val base = yaml(Triple("US-1", "a.example.com", "443"), Triple("JP-1", "b.example.com", "443"))
        check(fp(base) == fp(base), "the same text gives the same fingerprint")
        check(fp(base) == fp("# traffic: 1 GB\n" + base), "text outside the nodes does not change it")
        check(fp(base) != fp(yaml(Triple("US-1", "a.example.com", "443"), Triple("JP-1", "c.example.com", "443"))), "another server changes it")
        check(fp(base) != fp(yaml(Triple("US-1", "a.example.com", "443"), Triple("JP-1", "b.example.com", "8443"))), "another port changes it")
        check(fp(base) != fp(yaml(Triple("US-2", "a.example.com", "443"), Triple("JP-1", "b.example.com", "443"))), "another node name changes it (the country may change)")
        check(fp(base) != fp(yaml(Triple("JP-1", "b.example.com", "443"), Triple("US-1", "a.example.com", "443"))), "another node order changes it (candidates follow node order)")
        check(fp(base) != fp(base + "  - name: X\n    port: 1\n"), "an added unreadable node changes it")
        check(fp(base).length == 40, "it is a short fixed-size text")

        // network state: starts online; reports the return of the network once
        check(ProxyIpNetworkState.online, "without a report the network counts as available")
        check(!ProxyIpNetworkState.update(true), "online stays online: no return")
        check(!ProxyIpNetworkState.update(false) && !ProxyIpNetworkState.online, "going offline is no return")
        check(!ProxyIpNetworkState.update(false), "offline stays offline: no return")
        check(ProxyIpNetworkState.update(true) && ProxyIpNetworkState.online, "coming back reports the return once")
        check(!ProxyIpNetworkState.update(true), "and not again")
    }
}
