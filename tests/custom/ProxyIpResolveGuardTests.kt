package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpResolveGuard

object ProxyIpResolveGuardTests { // #180
    fun run() {
        check(ProxyIpResolveGuard.runWithTimeout(2_000L, {}) { "ok" } == "ok", "fast call returns its value")
        var stopped = false
        val slow = ProxyIpResolveGuard.runWithTimeout(50L, { stopped = true }) {
            Thread.sleep(500L)
            "late"
        }
        check(slow == null && stopped, "slow call returns null and is asked to stop")
        val failed = try {
            ProxyIpResolveGuard.runWithTimeout<String>(2_000L, {}) { throw IllegalStateException("boom") }
            false
        } catch (_: Exception) {
            true
        }
        check(failed, "a failing call is rethrown to the caller")
    }
}
