package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.GroupAlertKeys

object GroupAlertKeysTests {
    fun run() {
        check(GroupAlertKeys.of("", "").isEmpty(), "groupAlert: none")
        check(GroupAlertKeys.of("A, B", "") == setOf("over:A", "over:B"), "groupAlert: over")
        check(GroupAlertKeys.of("A", "A").size == 2, "groupAlert: one per kind")
    }
}
