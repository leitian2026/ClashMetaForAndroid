package com.github.kr328.clash.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceRename
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** CUSTOM #180: best-effort synchronization of saved IP-source rules after editor renames. */
internal suspend fun syncProxyIpSourceRename(
    context: Context,
    profileUuid: UUID,
    renames: List<Pair<String, String>>,
    definedNames: Set<String>,
) {
    try {
        val rule = withContext(Dispatchers.IO) {
            ProxyIpSourceStore.read(context, profileUuid)
        } ?: return
        val updated = withContext(Dispatchers.Default) {
            ProxyIpSourceRename.apply(rule, renames, definedNames)
        } ?: return
        withContext(Dispatchers.IO) {
            ProxyIpSourceStore.write(context, updated)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // CUSTOM #180: rule synchronization must not affect the editor's config application result.
    }
}
