package com.github.kr328.clash.service.custom

/** Pure persistence decision for rule-result recording. */
object ProxyIpSourceRecordPolicy {
    fun shouldWrite(previousLastAppliedAt: Long, previousResult: String?, nextResult: String, stateChanged: Boolean = false): Boolean =
        previousLastAppliedAt == 0L || previousResult != nextResult || stateChanged
}
