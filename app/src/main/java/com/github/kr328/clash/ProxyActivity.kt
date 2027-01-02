package com.github.kr328.clash

import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.custom.customNodeIpEvents // CUSTOM #185
import com.github.kr328.clash.custom.loadProxyPins // CUSTOM #188
import com.github.kr328.clash.custom.toggleProxyPin // CUSTOM #188
import com.github.kr328.clash.design.ProxyDesign
import com.github.kr328.clash.design.model.ProxyState
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ProxyActivity : BaseActivity<ProxyDesign>() {
    override suspend fun main() {
        val mode = withClash { queryOverride(Clash.OverrideSlot.Session).mode }
        val names = withClash { queryProxyGroupNames(uiStore.proxyExcludeNotSelectable) }
        val states = List(names.size) { ProxyState("?") }
        val unorderedStates = names.indices.map { names[it] to states[it] }.toMap()
        val reloadLock = Semaphore(10)

        val design = ProxyDesign(
            this,
            mode,
            names,
            uiStore
        )

        setContentDesign(design)

        design.requests.send(ProxyDesign.Request.ReloadAll)

        // CUSTOM #1: country of a manual group's selected node
        val selected = com.github.kr328.clash.custom.ProxySelectedCountry(
            design, names, states, unorderedStates, reloadLock,
        ) { uiStore.proxySort }

        // CUSTOM #185: show a running automatic test
        val autoPick = com.github.kr328.clash.custom.ProxyAutoPick(design, names, customNodeIpEvents())
        autoPick.refresh()

        while (isActive) {
            select<Unit> {
                autoPick.register(this, activityStarted) // CUSTOM #185
                events.onReceive {
                    when (it) {
                        Event.ProfileLoaded -> {
                            val newNames = withClash {
                                queryProxyGroupNames(uiStore.proxyExcludeNotSelectable)
                            }

                            if (newNames != names) {
                                startActivity(ProxyActivity::class.intent)

                                finish()
                            }
                        }
                        Event.ActivityStart -> {
                            autoPick.refresh() // CUSTOM #185
                            launch { loadProxyPins(design) } // CUSTOM #188
                            design.requests.trySend(ProxyDesign.Request.ShowCountry(design.currentPage)) // CUSTOM #1
                        }
                        else -> Unit
                    }
                }
                design.requests.onReceive {
                    when (it) {
                        ProxyDesign.Request.ReLaunch -> {
                            startActivity(ProxyActivity::class.intent)

                            finish()
                        }
                        ProxyDesign.Request.ReloadAll -> {
                            names.indices.forEach { idx ->
                                design.requests.trySend(ProxyDesign.Request.Reload(idx))
                            }
                        }
                        is ProxyDesign.Request.Reload -> {
                            launch {
                                val group = reloadLock.withPermit {
                                    withClash {
                                        queryProxyGroup(names[it.index], uiStore.proxySort)
                                    }
                                }
                                val state = states[it.index]

                                state.now = group.now

                                design.updateGroup(
                                    it.index,
                                    group.proxies,
                                    group.type == "Selector",
                                    state,
                                    unorderedStates
                                )

                                selected.loaded(it.index, group) // CUSTOM #1
                            }
                        }
                        is ProxyDesign.Request.Select -> {
                            withClash {
                                patchSelector(names[it.index], it.name)

                                states[it.index].now = it.name
                            }

                            design.requestRedrawVisible()

                            launch { selected.lookup(it.index, it.name) } // CUSTOM #1
                        }
                        is ProxyDesign.Request.ShowCountry -> { // CUSTOM #1
                            if (activityStarted) launch { selected.lookup(it.index) }
                        }
                        is ProxyDesign.Request.UrlTest -> {
                            launch {
                                withClash {
                                    healthCheck(names[it.index])
                                }

                                design.requests.send(ProxyDesign.Request.Reload(it.index))
                            }
                        }
                        // CUSTOM #1: a card's lightning button tests only that node's addresses
                        is ProxyDesign.Request.IpTest -> {
                            launch {
                                try {
                                    withClash {
                                        healthCheck(it.name)
                                    }

                                    val group = reloadLock.withPermit {
                                        withClash {
                                            queryProxyGroup(names[it.index], uiStore.proxySort)
                                        }
                                    }
                                    val state = states[it.index]

                                    state.now = group.now

                                    design.updateTestedNode(
                                        it.index,
                                        it.name,
                                        group.proxies,
                                        group.type == "Selector",
                                        state,
                                        unorderedStates
                                    )
                                } finally {
                                    design.endNodeIpTest(it.index, it.name)
                                }
                            }
                        }
                        is ProxyDesign.Request.TogglePin -> launch { toggleProxyPin(design, it.name) } // CUSTOM #188
                        is ProxyDesign.Request.PatchMode -> {
                            design.showModeSwitchTips()

                            withClash {
                                val o = queryOverride(Clash.OverrideSlot.Session)

                                o.mode = it.mode

                                patchOverride(Clash.OverrideSlot.Session, o)
                            }
                        }
                    }
                }
            }
        }
    }
}