package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.DomainResolution
import com.github.kr328.clash.service.custom.ProxyIpManualHandoff
import com.github.kr328.clash.service.custom.ProxyIpPreResolved
import com.github.kr328.clash.service.custom.ProxyIpResolveCache

object ProxyIpManualHandoffTests { // #180: preview hands its resolution to the next apply
    private val stamp = ProxyIpResolveCache.Stamp("src", 1L, 2L)

    private fun pre(resolution: DomainResolution) =
        ProxyIpPreResolved(listOf(ProxyIpPreResolved.Item("t1", stamp, setOf("a.example"), resolution)))

    fun run() {
        val ok = pre(DomainResolution(mapOf("a.example" to listOf("1.1.1.1")), 0, 0, emptySet()))
        val failed = pre(DomainResolution(emptyMap(), 0, 1, setOf("a.example")))
        val skipped = pre(DomainResolution(emptyMap(), 1, 0, setOf("a.example")))
        check(ok.complete && !failed.complete && !skipped.complete && !ProxyIpPreResolved.NONE.complete, "only a resolution without failure, skip or unresolved domain is complete")

        val handoff = ProxyIpManualHandoff()
        check(handoff.take("t1") == null, "nothing held at first")
        handoff.put("t1", ok)
        check(handoff.take("t2") == null, "another target gets nothing")
        check(handoff.take("t1") === ok, "the preview's resolution goes to the apply of the same target")
        check(handoff.take("t1") == null, "it is used once")

        handoff.put("t1", ok)
        handoff.put("t1", failed)
        check(handoff.take("t1") == null, "a failed preview replaces the held one with nothing: the apply resolves again")
        handoff.put("t1", skipped)
        check(handoff.take("t1") == null, "a skipped resolution is not handed over")
        handoff.put("t1", ProxyIpPreResolved.NONE)
        check(handoff.take("t1") == null, "an empty resolution is not handed over")

        handoff.put("t1", ok)
        handoff.clear()
        check(handoff.take("t1") == null, "clear (rule saved or deleted, subscription updated) drops it")

        handoff.put("t1", ok)
        val other = pre(DomainResolution(mapOf("a.example" to listOf("2.2.2.2")), 0, 0, emptySet()))
        handoff.put("t2", other)
        check(handoff.take("t1") == null && handoff.take("t2") === other, "a new preview of another target replaces the held one")
    }
}
