package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceEnabledStore
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyServerScanner
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.concurrent.thread

/** #180: event-triggered reruns of rules marked by [ProxyIpRerunMark]. Cheap checks run on the caller's thread. */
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
                            ?.let { runOnce(app, it) }
                    }
                }
            }
        }
    }

    /** Selection-event entry: records the chosen node name for automatic hosts rules and reruns. */
    fun onProxySelectionChanged(context: Context, selectedName: String) {
        if (!ProxyIpSourceEnabledStore.isEnabled(context)) return
        val app = context.applicationContext
        ProxyIpSourceStore.list(app).filter {
            it.mode == ProxyIpSourceRule.Mode.Hosts && it.hostsAutoTarget
        }.forEach { rule ->
            val updated = rule.copy(hostsDomain = selectedName, pendingRerun = if (CoreLoadedState.isLoaded) "" else ProxyIpRerunMark.CORE)
            if (ProxyIpSourceStore.write(app, updated) && CoreLoadedState.isLoaded) {
                thread(name = "custom-proxy-ip-selection") {
                    synchronized(ProxyIpSourceApplier.applyLock) {
                        runCatching { runBlocking { runOnce(app, updated) } }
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
                            runOnce(app, rule)
                        }
                    }
                }
            }
        }
    }

    /** Clears the marker before running, so every failure path afterwards writes back an unmarked rule. */
    private suspend fun runOnce(context: Context, rule: ProxyIpSourceRule) {
        val cleared = rule.copy(pendingRerun = "")
        if (!ProxyIpSourceStore.write(context, cleared)) return
        ProxyIpSourceApplier.applyRule(context, cleared, false, retry = true)
    }
}
