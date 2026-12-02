package com.github.kr328.clash.custom

import android.content.Context
import com.github.kr328.clash.service.custom.ConfigHistory
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

// CUSTOM (CUSTOM.md #38, not upstream): when the home page gets "the node in use works" (CUSTOM.md #37), the
// version of the active profile's config.yaml that is in use is marked as worked in the config history (the
// editor's history list shows "✓ worked" next to it, so a rollback can go back to a version that is known to work).
//
// Power: nothing runs on its own. It is called with the answer the home page reads anyway, does one small
// file comparison, and is skipped while the config file has not changed since the last mark.
// changes.md #38: the active profile is asked from the service only once after [invalidate] (the home page's fetch(),
// i.e. every event that can change the active profile or the loaded config); later calls only look at the file.
object ConfigVerified {
    private var lastKey = ""
    private var activeUuid: UUID? = null

    /** Forget which profile is active; the next [mark] asks the service again. */
    fun invalidate() {
        activeUuid = null
    }

    suspend fun mark(context: Context) {
        val uuid = activeUuid ?: (withProfile { queryActive() }?.uuid ?: return).also { activeUuid = it }
        val file = ConfigHistory.current(context, uuid) ?: return
        val key = "$uuid:${file.lastModified()}:${file.length()}"

        if (key == lastKey) return

        withContext(Dispatchers.IO) { ConfigHistory.markVerified(context, uuid) }

        lastKey = key
    }
}
