package com.github.kr328.clash.service.custom

/** Pure persistence decision for rule-result recording. */
object ProxyIpSourceRecordPolicy {
    fun shouldWrite(previousLastAppliedAt: Long, previousResult: String?, nextResult: String): Boolean =
        previousLastAppliedAt == 0L || previousResult != nextResult
}
