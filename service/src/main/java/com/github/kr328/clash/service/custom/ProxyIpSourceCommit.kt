package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.ProfileProcessor
import java.util.UUID

/**
 * CUSTOM #180: commits a prepared pending copy through [ProfileProcessor.apply] without keeping a
 * history version. [prepare] runs under the processor's own locks; returning false skips the commit.
 */
internal object ProxyIpSourceCommit {
    private class Skipped : Exception()

    suspend fun applyCustom(context: Context, uuid: UUID, prepare: suspend () -> Boolean): Boolean {
        ProxyIpSourceApplier.applyingTargetUuid = uuid // the apply() hook must ignore our own commit
        return try {
            ProfileProcessor.apply(context, uuid, null, false) {
                if (!prepare()) throw Skipped()
            }
            true
        } catch (_: Skipped) {
            false
        } finally {
            ProxyIpSourceApplier.applyingTargetUuid = null
        }
    }
}
