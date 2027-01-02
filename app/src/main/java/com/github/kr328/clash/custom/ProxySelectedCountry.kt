package com.github.kr328.clash.custom

import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.model.ProxyState
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// CUSTOM (CUSTOM.md #1): asks the country of a manual group's selected node when it is tapped or its page is
// shown, and replaces only that card. Runs only on those events; the core decides whether anything is asked.
class ProxySelectedCountry(
    private val design: ProxyDesign,
    private val names: List<String>,
    private val states: List<ProxyState>,
    private val links: Map<String, ProxyState>,
    private val reloadLock: Semaphore,
    private val sort: () -> ProxySort,
) {
    private val groups = arrayOfNulls<ProxyGroup>(names.size)

    /** A group was (re)read; when it is the shown one, its selected node is checked. */
    fun loaded(index: Int, group: ProxyGroup) {
        groups[index] = group

        if (index == design.currentPage) design.requests.trySend(ProxyDesign.Request.ShowCountry(index))
    }

    suspend fun lookup(index: Int, name: String = states[index].now) {
        val group = groups.getOrNull(index) ?: return

        if (group.type != "Selector") return

        val before = group.proxies.firstOrNull { it.name == name } ?: return

        if (SelectedCountryRule.known(before.ipDelays.map { it.country to it.inUse })) return

        withClash { healthCheck(REQUEST_PREFIX + name) }

        // a nested group: the node's card is on another page and is read when that page is
        if (before.isGroup) return

        val fresh = reloadLock.withPermit { withClash { queryProxyGroup(names[index], sort()) } }

        groups[index] = fresh

        val after = fresh.proxies.firstOrNull { it.name == name } ?: return

        if (before.ipDelays.map { it.country } == after.ipDelays.map { it.country }) return

        // a running card test reads the card again by itself; replacing it here would stop its spinner
        if (design.isNodeTesting(index, name)) return

        states[index].now = fresh.now

        design.updateTestedNode(index, name, fresh.proxies, true, states[index], links)
    }

    private companion object {
        // must match selectedPrefix in ipdelay/selectedlookup.go
        const val REQUEST_PREFIX = "\u0001country\u0001"
    }
}
