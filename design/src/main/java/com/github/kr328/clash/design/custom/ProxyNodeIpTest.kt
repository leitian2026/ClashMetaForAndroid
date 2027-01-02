package com.github.kr328.clash.design.custom

import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.design.adapter.ProxyAdapter
import com.github.kr328.clash.design.component.ProxyViewConfig
import com.github.kr328.clash.design.component.ProxyViewState
import com.github.kr328.clash.design.model.ProxyState

/**
 * CUSTOM.md #1: bookkeeping of the per-card lightning button on the proxy page (one instance per ProxyDesign).
 * Which cards are being tested lives in ProxyAdapter.ipTesting; this class starts a test, ends it, and after the
 * test replaces only the tested card. All methods run on the main thread.
 */
class ProxyNodeIpTest(
    private val config: ProxyViewConfig,
    private val groupBusy: (Int) -> Boolean,
    private val send: (Int, String) -> Unit,
) {
    private val adapters = ArrayList<ProxyAdapter>()

    /** Registers the adapter of the next group (in group order) and hooks its card buttons. */
    fun add(adapter: ProxyAdapter): ProxyAdapter {
        val index = adapters.size

        adapters.add(adapter)

        adapter.ipTestClicked = { name -> begin(index, name) }

        return adapter
    }

    fun testing(index: Int, name: String): Boolean = adapters.getOrNull(index)?.ipTesting?.contains(name) == true

    private fun begin(index: Int, name: String) {
        // the whole group is being tested by the big button: this card is covered by that test
        if (groupBusy(index)) return

        val adapter = adapters[index]

        if (!adapter.ipTesting.add(name)) return

        rebind(adapter, name)

        send(index, name)
    }

    /** Clears the spinner of a card whose test ended without a refresh (failure); no-op when already cleared. */
    fun end(index: Int, name: String) {
        val adapter = adapters.getOrNull(index) ?: return

        if (adapter.ipTesting.remove(name)) rebind(adapter, name)
    }

    /**
     * Replaces only the tested card with its fresh data.
     * @return false when the card list no longer lines up with [proxies]; the caller then refreshes the whole group.
     */
    fun replace(index: Int, name: String, proxies: List<Proxy>, parent: ProxyState): Boolean {
        val adapter = adapters.getOrNull(index) ?: return false

        adapter.ipTesting.remove(name)

        val old = adapter.states

        if (old.size != proxies.size) return false

        for (i in old.indices) {
            if (old[i].proxy.name != proxies[i].name) return false
        }

        val position = old.indexOfFirst { it.proxy.name == name }

        if (position < 0) return false

        val fresh = ProxyViewState(config, proxies[position], parent, null)

        adapter.states = old.toMutableList().also { it[position] = fresh }
        adapter.notifyItemChanged(position, PAYLOAD)

        return true
    }

    private fun rebind(adapter: ProxyAdapter, name: String) {
        val position = adapter.states.indexOfFirst { it.proxy.name == name }

        // a payload keeps the same card view (no cross-fade), so the spinner is not interrupted
        if (position >= 0) adapter.notifyItemChanged(position, PAYLOAD)
    }

    private companion object {
        const val PAYLOAD = "ipTest"
    }
}
