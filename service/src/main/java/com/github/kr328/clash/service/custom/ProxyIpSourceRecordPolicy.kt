package com.github.kr328.clash.service.custom

/** CUSTOM #180: pure persistence decision for rule-result recording. */
object ProxyIpSourceRecordPolicy {
    fun shouldWrite(
        previousLastAppliedAt: Long,
        previousResult: String?,
        nextResult: String,
        stateChanged: Boolean = false,
        applied: Boolean = false,
    ): Boolean = applied || previousLastAppliedAt == 0L || previousResult != nextResult || stateChanged
}
