package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.concurrent.thread

/** CUSTOM #180: event-triggered reruns of rules marked by [ProxyIpRerunMark]. Cheap checks run on the caller's thread. */
object ProxyIpSourceRerun {
    fun onTargetReleasedAsync(context: Context, targetUuid: UUID) {
        if (ProxyIpSourceApplier.applyingTargetUuid == targetUuid) return
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val app = context.applicationContext
        val marked = runCatching { ProxyIpSourceStore.read(app, targetUuid)?.pendingRerun }.getOrNull()
        if (marked != ProxyIpRerunMark.TARGET) return
        thread(name = "custom-proxy-ip-target-released") {
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.read(app, targetUuid)
                            ?.takeIf { it.pendingRerun == ProxyIpRerunMark.TARGET }
                            ?.let { ProxyIpSourceApplier.applyRule(app, it, false, retry = true) }
                    }
                }
            }
        }
    }

    fun onCoreLoadedAsync(context: Context) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context) || !ProxyIpSourceStore.hasAnyRule(context)) return
        val app = context.applicationContext
        val marked = runCatching { ProxyIpSourceStore.list(app).any { it.pendingRerun == ProxyIpRerunMark.CORE } }
            .getOrDefault(false)
        if (!marked) return
        thread(name = "custom-proxy-ip-core-loaded") {
            synchronized(ProxyIpSourceApplier.applyLock) {
                runCatching {
                    runBlocking {
                        ProxyIpSourceStore.list(app).filter { it.pendingRerun == ProxyIpRerunMark.CORE }.forEach { rule ->
                            ProxyIpSourceApplier.applyRule(app, rule, false, retry = true)
                        }
                    }
                }
            }
        }
    }
}
