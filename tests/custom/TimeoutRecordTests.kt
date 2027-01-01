package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.TimeoutRecord

object TimeoutRecordTests {
    fun run() {
        check(TimeoutRecord.of(0L, emptyList()) == TimeoutRecord.UNTESTED, "timeoutRecord: never tested")
        check(TimeoutRecord.of(0L, listOf(0 to 0L)) == TimeoutRecord.UNTESTED, "timeoutRecord: address not tested")
        check(TimeoutRecord.of(5L, emptyList()) == 5L, "timeoutRecord: core only")
        check(TimeoutRecord.of(0L, listOf(0 to 7L, 0 to 3L)) == 7L, "timeoutRecord: per-IP only")
        check(TimeoutRecord.of(0L, listOf(0 to 7L, 90 to 3L)) == TimeoutRecord.PASSED, "timeoutRecord: one answered")
        check(TimeoutRecord.of(5L, listOf(0 to 7L)) == 7L, "timeoutRecord: per-IP is later")
        check(TimeoutRecord.of(5L, listOf(90 to 7L)) == 5L, "timeoutRecord: core failure stays")
    }
}
