package com.github.kr328.clash.service.custom

import android.content.Context
import android.os.Bundle
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import java.util.UUID

/**
 * CUSTOM #180: page actions (save / preview / run now / restore / delete rule) must run in the
 * :background process, where the core, [CoreLoadedState] and the [com.github.kr328.clash.service.ProfileProcessor]
 * locks live. The page reaches this through the existing StatusProvider (also in :background), so no
 * new component is registered and nothing is polled.
 */
object ProxyIpSourceBridge {
    const val METHOD = "proxyIpSource"

    const val KEY_OP = "op"
    const val KEY_RULE = "rule"
    const val KEY_TARGET = "target"
    const val KEY_RESTORE = "restore"
    const val KEY_OK = "ok"
    const val KEY_TEXT = "text"
    const val KEY_ENABLED = "enabled"
    const val KEY_SOURCE = "source"

    const val OP_SAVE = "save"
    const val OP_PREVIEW = "preview"
    const val OP_RUN = "run"
    const val OP_RESTORE = "restore"
    const val OP_DELETE = "delete"
    const val OP_CLEAR_HISTORY = "clearHistory"
    const val OP_GET_ENABLED = "getEnabled"
    const val OP_SET_ENABLED = "setEnabled"
    const val OP_COUNTS = "ipCounts"
    const val OP_RESOLVE_COUNTS = "resolveCounts"

    fun answer(context: Context, extras: Bundle?): Bundle {
        val result = Bundle()
        val args = extras ?: return result.apply { putBoolean(KEY_OK, false) }
        try {
            val target = args.getString(KEY_TARGET)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            when (args.getString(KEY_OP)) {
                OP_SAVE -> {
                    val rule = args.getString(KEY_RULE)?.let(ProxyIpSourceStore::fromJson)
                    result.putBoolean(KEY_OK, rule != null && ProxyIpSourceApplier.saveBlocking(context, rule))
                }
                OP_PREVIEW -> result.putText(target) { ProxyIpSourceApplier.previewBlocking(context, it) }
                OP_RUN -> result.putText(target) { ProxyIpSourceApplier.runNowBlocking(context, it) }
                OP_RESTORE -> result.putText(target) { ProxyIpSourceApplier.restoreBlocking(context, it) }
                OP_DELETE -> result.putBoolean(
                    KEY_OK,
                    target != null && ProxyIpSourceApplier.deleteRuleBlocking(
                        context, target, args.getBoolean(KEY_RESTORE, false),
                    ),
                )
                OP_CLEAR_HISTORY -> result.putBoolean(
                    KEY_OK, target != null && ProxyIpSourceApplier.clearHistoryBlocking(context, target),
                )
                // The master switch lives only in this process: the page and the backup read and write it through here.
                OP_GET_ENABLED -> result.putEnabled(ProxyIpSourceEnabledStore.isEnabled(context))
                OP_SET_ENABLED -> {
                    ProxyIpSourceEnabledStore.setEnabled(context, args.getBoolean(KEY_ENABLED, true))
                    result.putEnabled(ProxyIpSourceEnabledStore.isEnabled(context))
                }
                // CUSTOM #180: per-country IP counts from the caches (no core query, no network)
                OP_COUNTS -> {
                    result.putBoolean(KEY_OK, true)
                    result.putString(KEY_TEXT, ProxyIpIpCounts.encoded(context, args.getString(KEY_SOURCE).orEmpty()))
                }
                // CUSTOM #180: the picker's "解析域名" button (user action only); the text is what to tell the user, empty when all was resolved
                OP_RESOLVE_COUNTS -> {
                    result.putBoolean(KEY_OK, true)
                    result.putString(KEY_TEXT, ProxyIpCountsResolver.run(context, args.getString(KEY_SOURCE).orEmpty()))
                }
                else -> result.putBoolean(KEY_OK, false)
            }
        } catch (e: Exception) {
            result.putBoolean(KEY_OK, false)
            result.putString(KEY_TEXT, e.message ?: e.javaClass.simpleName)
        }
        return result
    }

    private fun Bundle.putEnabled(enabled: Boolean) {
        putBoolean(KEY_OK, true)
        putBoolean(KEY_ENABLED, enabled)
    }

    private fun Bundle.putText(target: UUID?, block: (UUID) -> String) {
        if (target == null) {
            putBoolean(KEY_OK, false)
        } else {
            putBoolean(KEY_OK, true)
            putString(KEY_TEXT, block(target))
        }
    }
}
