package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpRerunMark

object ProxyIpRerunMarkTests { // CUSTOM #180
    fun run() {
        check(ProxyIpRerunMark.afterPlan(false, false, 0) == "", "successful automatic run clears the marker")
        check(ProxyIpRerunMark.afterPlan(false, false, 2) == "core", "skipped domain nodes ask for a core rerun")
        check(ProxyIpRerunMark.afterPlan(true, false, 2) == "", "manual run never leaves a marker")
        check(ProxyIpRerunMark.afterPlan(false, true, 2) == "", "rerun never marks again even with skipped domains")
        check(ProxyIpRerunMark.afterBlocked(false, false) == "target", "blocked automatic run marks the target")
        check(ProxyIpRerunMark.afterBlocked(false, true) == "", "blocked rerun does not mark again")
        check(ProxyIpRerunMark.afterBlocked(true, false) == "", "blocked manual run clears the marker")
    }
}
