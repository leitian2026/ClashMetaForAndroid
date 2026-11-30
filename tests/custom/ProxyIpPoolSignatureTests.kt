package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpPoolSignature

object ProxyIpPoolSignatureTests {
    fun run() {
        val ports = mapOf("A" to setOf("443"), "B" to setOf("2980", "443"))
        check(ProxyIpPoolSignature.create(listOf("A", "B"), ports, false) == "A|B", "pool signature preserves IP order")
        check(ProxyIpPoolSignature.create(listOf("A", "B"), ports, true) == "A:443|B:443,2980", "port signature sorts port values deterministically")
        check(ProxyIpPoolSignature.create(listOf("B", "A"), ports, false) != ProxyIpPoolSignature.create(listOf("A", "B"), ports, false), "changed pool order changes signature")
    }
}
