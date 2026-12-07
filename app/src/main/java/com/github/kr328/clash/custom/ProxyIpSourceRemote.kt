package com.github.kr328.clash.custom

import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.github.kr328.clash.common.constants.Authorities
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.service.custom.ProxyIpSourceBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** CUSTOM #180: calls the :background process (blocking, so always off the main thread). */
object ProxyIpSourceRemote {
    private fun call(context: Context, extras: Bundle): Bundle? = try {
        val uri = Uri.Builder().scheme("content").authority(Authorities.STATUS_PROVIDER).build()
        context.contentResolver.call(uri, ProxyIpSourceBridge.METHOD, null, extras)
    } catch (_: Exception) {
        null
    }

    private fun request(op: String, target: String? = null, build: Bundle.() -> Unit = {}): Bundle =
        Bundle().apply {
            putString(ProxyIpSourceBridge.KEY_OP, op)
            if (target != null) putString(ProxyIpSourceBridge.KEY_TARGET, target)
            build()
        }

    suspend fun save(context: Context, rule: ProxyIpSourceRule): Boolean = withContext(Dispatchers.IO) {
        call(context, request(ProxyIpSourceBridge.OP_SAVE) {
            putString(ProxyIpSourceBridge.KEY_RULE, ProxyIpSourceStore.toJson(rule))
        })?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true
    }

    suspend fun preview(context: Context, targetUuid: String): String =
        text(context, ProxyIpSourceBridge.OP_PREVIEW, targetUuid)

    suspend fun runNow(context: Context, targetUuid: String): String =
        text(context, ProxyIpSourceBridge.OP_RUN, targetUuid)

    suspend fun restore(context: Context, targetUuid: String): String =
        text(context, ProxyIpSourceBridge.OP_RESTORE, targetUuid)

    suspend fun deleteRule(context: Context, targetUuid: String, restoreFirst: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            call(context, request(ProxyIpSourceBridge.OP_DELETE, targetUuid) {
                putBoolean(ProxyIpSourceBridge.KEY_RESTORE, restoreFirst)
            })?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true
        }

    suspend fun clearHistory(context: Context, targetUuid: String): Boolean = withContext(Dispatchers.IO) {
        call(context, request(ProxyIpSourceBridge.OP_CLEAR_HISTORY, targetUuid))?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true
    }

    /** CUSTOM #180: IP counts per country of a source, read from the caches in :background; empty text when unknown or unreachable. */
    suspend fun ipCounts(context: Context, sourceUuid: String): String = withContext(Dispatchers.IO) {
        val result = call(context, request(ProxyIpSourceBridge.OP_COUNTS) { putString(ProxyIpSourceBridge.KEY_SOURCE, sourceUuid) })
        if (result?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true) result.getString(ProxyIpSourceBridge.KEY_TEXT).orEmpty() else ""
    }

    /** CUSTOM #180: resolves the source's still unresolved domains in :background (one core query per batch); the text to show, empty when all was resolved. */
    suspend fun resolveIpCounts(context: Context, sourceUuid: String): String = withContext(Dispatchers.IO) {
        val result = call(context, request(ProxyIpSourceBridge.OP_RESOLVE_COUNTS) { putString(ProxyIpSourceBridge.KEY_SOURCE, sourceUuid) })
        if (result?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true) result.getString(ProxyIpSourceBridge.KEY_TEXT).orEmpty() else "无法连接后台进程"
    }

    /** The master switch as the :background process holds it; null when that process cannot be reached. */
    suspend fun getEnabled(context: Context): Boolean? = withContext(Dispatchers.IO) {
        enabledOf(call(context, request(ProxyIpSourceBridge.OP_GET_ENABLED)))
    }

    /** Writes the switch in the :background process; returns the value stored there, or null when unreachable. */
    suspend fun setEnabled(context: Context, enabled: Boolean): Boolean? = withContext(Dispatchers.IO) {
        enabledOf(call(context, request(ProxyIpSourceBridge.OP_SET_ENABLED) {
            putBoolean(ProxyIpSourceBridge.KEY_ENABLED, enabled)
        }))
    }

    private fun enabledOf(result: Bundle?): Boolean? =
        if (result?.getBoolean(ProxyIpSourceBridge.KEY_OK, false) == true) {
            result.getBoolean(ProxyIpSourceBridge.KEY_ENABLED, true)
        } else null

    private suspend fun text(context: Context, op: String, targetUuid: String): String =
        withContext(Dispatchers.IO) {
            val result = call(context, request(op, targetUuid))
            when {
                result == null -> "无法连接后台进程"
                result.getBoolean(ProxyIpSourceBridge.KEY_OK, false) ->
                    result.getString(ProxyIpSourceBridge.KEY_TEXT).orEmpty()
                else -> result.getString(ProxyIpSourceBridge.KEY_TEXT) ?: "操作失败"
            }
        }
}
