package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.GroupAlertKeys

object GroupAlertKeysTests {
    fun run() {
        check(GroupAlertKeys.of("", "", "").isEmpty(), "groupAlert: none")
        check(GroupAlertKeys.of("A, B", "", "") == setOf("over:A", "over:B"), "groupAlert: over")
        check(
            GroupAlertKeys.of("", "", "A 420ms") == GroupAlertKeys.of("", "", "A 510ms"),
            "groupAlert: a new delay is the same notice",
        )
        check(GroupAlertKeys.of("A", "A", "A 420ms").size == 3, "groupAlert: one per kind")
    }
}
