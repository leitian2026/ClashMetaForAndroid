package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.TestTime

object TestTimeTests {
    fun run() {
        check(TestTime.latest(0L, emptyList()) == 0L, "testTime: never tested")
        check(TestTime.latest(5L, emptyList()) == 5L, "testTime: core only")
        check(TestTime.latest(0L, listOf(0L, 7L)) == 7L, "testTime: per-IP only")
        check(TestTime.latest(9L, listOf(7L)) == 9L, "testTime: core is later")
        check(TestTime.latest(5L, listOf(7L, 3L)) == 7L, "testTime: per-IP is later")
    }
}
