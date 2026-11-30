package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpPoolSignature

object ProxyIpPoolSignatureTests {
    fun run() {
        val ports = mapOf("A" to setOf("443"), "B" to setOf("2980", "443"))
        check(ProxyIpPoolSignature.create(listOf("A", "B"), ports, false) == "A|B", "pool signature preserves IP order")
        check(ProxyIpPoolSignature.create(listOf("A", "B"), ports, true) == "A:443|B:2980,443", "port signature sorts port values deterministically")
        check(ProxyIpPoolSignature.create(listOf("B", "A"), ports, false) != ProxyIpPoolSignature.create(listOf("A", "B"), ports, false), "changed pool order changes signature")
        val signature = ProxyIpPoolSignature.create(listOf("A", "B"), ports, false)
        check(ProxyIpPoolSignature.shouldKeepPrevious(false, listOf("A", "B"), listOf("A", "B"), signature, signature), "same pool signature retains prior selection")
        check(!ProxyIpPoolSignature.shouldKeepPrevious(true, listOf("A", "B"), listOf("A", "B"), signature, signature), "manual execution always rotates")
        check(ProxyIpPoolSignature.shouldKeepPrevious(false, listOf("A"), listOf("A", "B"), signature, signature), "partial previous selection is retained with unchanged pool")
        check(!ProxyIpPoolSignature.shouldKeepPrevious(false, listOf("A"), listOf("A", "B"), signature, "changed"), "changed pool signature rotates")
        check(!ProxyIpPoolSignature.shouldKeepPrevious(false, listOf("old"), listOf("A", "B"), signature, signature), "previous IP outside pool rotates")
    }
}
