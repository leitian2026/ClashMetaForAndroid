package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpSourceRecordPolicy

object ProxyIpSourceRecordPolicyTests { // CUSTOM #180
    fun run() {
        check(ProxyIpSourceRecordPolicy.shouldWrite(0L, "", ""), "initial timestamp is persisted")
        check(!ProxyIpSourceRecordPolicy.shouldWrite(123L, "same", "same"), "unchanged result without apply skips persistence")
        check(ProxyIpSourceRecordPolicy.shouldWrite(123L, "same", "same", applied = true), "successful same-result apply refreshes timestamp")
        check(!ProxyIpSourceRecordPolicy.shouldWrite(123L, "same", "same", applied = false), "no-op does not refresh timestamp")
        check(ProxyIpSourceRecordPolicy.shouldWrite(123L, "old", "new"), "changed result persists")
        check(ProxyIpSourceRecordPolicy.shouldWrite(123L, null, "new"), "missing prior record persists")
        check(ProxyIpSourceRecordPolicy.shouldWrite(123L, "same", "same", stateChanged = true), "state metadata change persists despite unchanged result")
        check(ProxyIpSourceRecordPolicy.shouldWrite(123L, "same", "failed", applied = false), "failure result can persist without marking an application")
    }
}
