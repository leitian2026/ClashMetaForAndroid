package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpRerunMark

object ProxyIpRerunMarkTests { // CUSTOM #180
    fun run() {
        check(ProxyIpRerunMark.afterPlan(false, 0) == "", "successful automatic run clears the marker")
        check(ProxyIpRerunMark.afterPlan(false, 2) == "core", "skipped domain nodes ask for a core rerun")
        check(ProxyIpRerunMark.afterPlan(true, 2) == "", "manual run never leaves a marker")
        check(ProxyIpRerunMark.afterBlocked(false, false, "") == "target", "blocked automatic run marks the target")
        check(ProxyIpRerunMark.afterBlocked(false, false, "core") == "target", "blocked automatic run replaces a core marker")
        check(ProxyIpRerunMark.afterBlocked(false, true, "target") == "target", "blocked rerun keeps its target marker")
        check(ProxyIpRerunMark.afterBlocked(false, true, "core") == "core", "blocked rerun keeps its core marker")
        check(ProxyIpRerunMark.afterBlocked(true, false, "target") == "", "blocked manual run clears the marker")
    }
}
