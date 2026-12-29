package com.github.kr328.clash.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.custom.AutoPickStatus
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.ticker
import kotlinx.coroutines.selects.SelectBuilder

// CUSTOM (CUSTOM.md #185): follows the running tests on the proxy page. Re-read on the core's event; the
// 1 s ticker exists only while a test runs and is only taken while the page is started.
class ProxyAutoPick(
    private val design: ProxyDesign,
    private val names: List<String>,
    private val events: Channel<Unit>,
) {
    private var status: AutoPickStatus? = null
    private var ticks: ReceiveChannel<Unit>? = null

    suspend fun refresh() {
        val next = AutoPickStatus.parse(withClash { queryCustomConnections(CustomConnections.SORT_AUTOPICK, "") })
        val done = (status?.groups ?: emptySet()) - (next?.groups ?: emptySet())

        status = next
        design.showAutoPick(next)

        if (next == null) {
            ticks?.cancel()
            ticks = null
        } else if (ticks == null) {
            ticks = ticker(1000L)
        }

        // a finished group has new results: read that page again. A manual test reloads by itself when all of it
        // is done; reloading here would stop its spinner early.
        done.forEach {
            val index = names.indexOf(it)
            if (index >= 0 && !design.isUrlTesting(index)) design.requests.trySend(ProxyDesign.Request.Reload(index))
        }
    }

    fun register(select: SelectBuilder<Unit>, started: Boolean) {
        with(select) {
            events.onReceive { refresh() }
            if (started) {
                ticks?.onReceive { design.showAutoPick(status) }
            }
        }
    }
}
