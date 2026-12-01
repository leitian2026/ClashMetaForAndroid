package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.service.ProfileProcessor
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.data.Pending
import com.github.kr328.clash.service.data.PendingDao
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.pendingDir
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

    /**
     * Inside [applyCustom]'s prepare step: copies the imported folder to a pending copy holding [text].
     * Returns false (leaving nothing behind) when the target is not a plain file profile, is already
     * being edited, or the copy fails; true means the caller must release the pending copy if the commit later fails.
     */
    suspend fun stagePending(context: Context, targetUuid: UUID, text: String): Boolean {
        val imported = ImportedDao().queryByUUID(targetUuid) ?: return false
        if (imported.type != Profile.Type.File || PendingDao().queryByUUID(targetUuid) != null) return false
        val pendingFolder = context.pendingDir.resolve(targetUuid.toString())
        return try {
            pendingFolder.deleteRecursively()
            context.importedDir.resolve(targetUuid.toString()).copyRecursively(pendingFolder, overwrite = true)
            PendingDao().insert(
                Pending(
                    uuid = targetUuid,
                    name = imported.name,
                    type = imported.type,
                    source = imported.source,
                    interval = imported.interval,
                    upload = 0,
                    download = 0,
                    total = 0,
                    expire = 0,
                    ageSecretKey = imported.ageSecretKey,
                )
            )
            pendingFolder.resolve("config.yaml").writeText(text, Charsets.UTF_8)
            true
        } catch (_: Exception) {
            PendingDao().remove(targetUuid)
            pendingFolder.deleteRecursively()
            false
        }
    }
}
