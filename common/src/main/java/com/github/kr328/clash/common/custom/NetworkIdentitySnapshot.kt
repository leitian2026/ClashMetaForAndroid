package com.github.kr328.clash.common.custom

/** Atomic cross-process snapshot: service writes; the app process reads. */
data class NetworkIdentitySnapshot(
    val signature: String,
    val operator: String = "",
    val province: String = "",
    val city: String = "",
    val error: String = "",
    val source: String = "",
    val checkedAt: Long = 0L,
    val rawOperator: String = "",
    val diagnostic: String = "",
    val switchResult: String = "",
    val switchError: String = "",
    val switchNotice: String = "",
    val switchMissing: String = "",
    val switchAt: Long = 0L, // when the switch texts above were written, 0 when there are none
) {
    val hasIdentity: Boolean get() = operator.isNotEmpty() || province.isNotEmpty() || city.isNotEmpty()
    val hasNetworkError: Boolean get() = error.isNotEmpty() || switchError.isNotEmpty() || switchMissing.isNotEmpty()
    val hasSwitchText: Boolean get() = switchTexts.any { it.isNotEmpty() }
    private val switchTexts get() = listOf(switchResult, switchError, switchNotice, switchMissing)

    /** For writing over [previous]: the time stays while the switch texts are unchanged. */
    fun stampSwitch(previous: NetworkIdentitySnapshot?, now: Long): NetworkIdentitySnapshot = copy(
        switchAt = when {
            !hasSwitchText -> 0L
            previous != null && previous.switchTexts == switchTexts && previous.switchAt > 0 -> previous.switchAt
            else -> now
        },
    )
}
