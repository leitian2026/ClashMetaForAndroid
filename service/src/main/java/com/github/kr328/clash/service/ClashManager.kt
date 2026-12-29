package com.github.kr328.clash.service

import android.content.Context
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.*
import com.github.kr328.clash.service.custom.NodeIpNotifier
import com.github.kr328.clash.service.custom.NetworkRetest // CUSTOM #168
import com.github.kr328.clash.service.custom.CarrierSwitch // CUSTOM (CUSTOM.md #169)
import com.github.kr328.clash.service.custom.ProxyIpSourceRerun // CUSTOM #180
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel

class ClashManager(private val context: Context) : IClashManager,
    CoroutineScope by CoroutineScope(Dispatchers.IO) {
    private val store = ServiceStore(context)
    private var logReceiver: ReceiveChannel<LogMessage>? = null

    override fun queryTunnelState(): TunnelState {
        NodeIpNotifier.start(context) // CUSTOM: CUSTOM.md #7

        return Clash.queryTunnelState()
    }

    // CUSTOM: CUSTOM.md #8
    override fun queryCustomConnections(sort: Int, filter: String): String {
        return CustomConnections.query(sort, filter)
    }

    // CUSTOM #158: forward progress through the existing native logcat subscription.
    override fun queryCustomConnectionsWithProgress(sort: Int, filter: String, observer: ILogObserver): String {
        val channel = Clash.subscribeLogcat()
        val finished = CompletableDeferred<Unit>()
        val forwarder = launch {
            try {
                while (isActive) {
                    val message = channel.receive()
                    when {
                        message.message.startsWith("[APP] IP_DOWNLOAD_PROGRESS|") -> observer.newItem(message)
                        message.message == "[APP] IP_DOWNLOAD_END" -> {
                            observer.newItem(message)
                            finished.complete(Unit)
                            break
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finished.complete(Unit)
            }
        }
        return try {
            val result = CustomConnections.query(sort, filter)
            runBlocking { withTimeoutOrNull(1500L) { finished.await() } }
            result
        } finally {
            forwarder.cancel()
            channel.cancel()
            // Match setLogObserver(): release the native callback after its channel is closed.
            Clash.forceGc()
        }
    }

    // CUSTOM: CUSTOM.md #8
    override fun closeCustomConnection(id: String): Boolean {
        return CustomConnections.close(id)
    }

    override fun queryTrafficTotal(): Long {
        return Clash.queryTrafficTotal()
    }

    override fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String> {
        return Clash.queryGroupNames(excludeNotSelectable)
    }

    override fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup {
        return Clash.queryGroup(name, proxySort)
    }

    override fun queryConfiguration(): UiConfiguration {
        return Clash.queryConfiguration()
    }

    override fun queryProviders(): ProviderList {
        return ProviderList(Clash.queryProviders())
    }

    override fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride {
        return Clash.queryOverride(slot)
    }

    // CUSTOM (CUSTOM.md #169): explicit save action; uses the same service-side matcher as network events.
    override fun applyCarrierSwitch() {
        CarrierSwitch.applyCurrent(context)
    }

    // CUSTOM (CUSTOM.md #168)
    override suspend fun retryNetworkIdentity(force: Boolean) {
        val done = CompletableDeferred<Unit>()
        NetworkRetest.retryIdentity(context, force) { done.complete(Unit) }
        done.await()
    }

    override fun patchSelector(group: String, name: String): Boolean {
        return Clash.patchSelector(group, name).also {
            val current = store.activeProfile ?: return@also

            if (it) {
                SelectionDao().setSelected(Selection(current, group, name))
                CarrierSwitch.clearSwitchResult(context) // CUSTOM #169: manual selection invalidates the old auto result
                ProxyIpSourceRerun.onProxySelectionChanged(context, group, name) // CUSTOM #180: runs here in :background, where the core is
                CustomConnections.query(CustomConnections.SORT_RETEST, "pick") // CUSTOM #185: the choice may bring a group into use
            } else {
                SelectionDao().removeSelected(current, group)
            }
        }
    }

    // CUSTOM (CUSTOM.md #185): a manual test of a url-test group also drops the stored tap, or a reload would pin it again.
    private suspend fun forgetAutoPin(group: String) {
        val current = store.activeProfile ?: return
        if (SelectionDao().querySelections(current).none { it.proxy == group }) return
        if (Clash.queryGroup(group, ProxySort.Default).type == "URLTest") {
            SelectionDao().removeSelected(current, group)
        }
    }

    override fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride) {
        Clash.patchOverride(slot, configuration)

        context.sendOverrideChanged()
    }

    override fun clearOverride(slot: Clash.OverrideSlot) {
        Clash.clearOverride(slot)
    }

    override suspend fun healthCheck(group: String) {
        forgetAutoPin(group) // CUSTOM #185
        return Clash.healthCheck(group).await()
    }

    override suspend fun updateProvider(type: Provider.Type, name: String) {
        return Clash.updateProvider(type, name).await()
    }

    override fun setLogObserver(observer: ILogObserver?) {
        synchronized(this) {
            logReceiver?.apply {
                cancel()

                Clash.forceGc()
            }

            if (observer != null) {
                logReceiver = Clash.subscribeLogcat().also { c ->
                    launch {
                        try {
                            while (isActive) {
                                observer.newItem(c.receive())
                            }
                        } catch (e: CancellationException) {
                            // intended behavior
                            // ignore
                        } catch (e: Exception) {
                            Log.w("UI crashed", e)
                        } finally {
                            withContext(NonCancellable) {
                                c.cancel()

                                Clash.forceGc()
                            }
                        }
                    }
                }
            }
        }
    }
}