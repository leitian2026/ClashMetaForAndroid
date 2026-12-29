package com.github.kr328.clash.custom

import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.custom.AutoPickStatus
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.ticker
import kotlinx.coroutines.selects.SelectBuilder

// CUSTOM (CUSTOM.md #185): follows the automatic test on the proxy page. Re-read on the core's event; the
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
        val done = status?.group?.takeIf { it != next?.group }

        status = next
        design.showAutoPick(next)

        if (next == null) {
            ticks?.cancel()
            ticks = null
        } else if (ticks == null) {
            ticks = ticker(1000L)
        }

        // the tested group has picked: read that page again
        val index = done?.let { names.indexOf(it) } ?: -1
        if (index >= 0) design.requests.trySend(ProxyDesign.Request.Reload(index))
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
