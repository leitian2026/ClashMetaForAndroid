package com.github.kr328.clash.design

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.Toast
import androidx.viewpager2.widget.ViewPager2
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.design.adapter.ProxyAdapter
import com.github.kr328.clash.design.adapter.ProxyPageAdapter
import com.github.kr328.clash.design.component.ProxyMenu
import com.github.kr328.clash.design.component.ProxyViewConfig
import com.github.kr328.clash.design.custom.ProxyNodeIpTest
import com.github.kr328.clash.design.databinding.DesignProxyBinding
import com.github.kr328.clash.design.model.ProxyState
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.design.util.root
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProxyDesign(
    context: Context,
    overrideMode: TunnelState.Mode?,
    groupNames: List<String>,
    uiStore: UiStore,
) : Design<ProxyDesign.Request>(context) {
    sealed class Request {
        object ReloadAll : Request()
        object ReLaunch : Request()

        data class PatchMode(val mode: TunnelState.Mode?) : Request()
        data class Reload(val index: Int) : Request()
        data class Select(val index: Int, val name: String) : Request()
        data class UrlTest(val index: Int) : Request()
        data class IpTest(val index: Int, val name: String) : Request() // CUSTOM #1: one card's lightning button
        data class ShowCountry(val index: Int) : Request() // CUSTOM #1: a group's page is shown
        data class TogglePin(val name: String) : Request() // CUSTOM #188
    }

    private val binding = DesignProxyBinding
        .inflate(context.layoutInflater, context.root, false)

    private var config = ProxyViewConfig(context, uiStore.proxyLine)

    // CUSTOM #1: per-card lightning button bookkeeping
    private val ipTest = ProxyNodeIpTest(
        config,
        { index -> adapter.states[index].urlTesting },
        { index, name -> requests.trySend(Request.IpTest(index, name)) },
    )

    private val menu: ProxyMenu by lazy {
        ProxyMenu(context, binding.menuView, overrideMode, uiStore, requests) {
            config.proxyLine = uiStore.proxyLine
        }
    }

    private val adapter: ProxyPageAdapter
        get() = binding.pagesView.adapter!! as ProxyPageAdapter

    private var horizontalScrolling = false
    private val verticalBottomScrolled: Boolean
        get() = adapter.states[binding.pagesView.currentItem].bottom
    private var urlTesting: Boolean
        get() = adapter.states[binding.pagesView.currentItem].urlTesting
        set(value) {
            adapter.states[binding.pagesView.currentItem].urlTesting = value
        }

    override val root: View = binding.root

    private val autoPickTab = com.github.kr328.clash.design.custom.ProxyAutoPickTab(groupNames) // CUSTOM #185

    private val selectedScroll by lazy { // CUSTOM #186
        com.github.kr328.clash.design.custom.ProxySelectedScroll(binding.pagesView, adapter)
    }

    fun isUrlTesting(position: Int): Boolean = adapter.states[position].urlTesting // CUSTOM #185

    val currentPage: Int get() = binding.pagesView.currentItem // CUSTOM #1

    fun isNodeTesting(position: Int, name: String): Boolean = ipTest.testing(position, name) // CUSTOM #1

    suspend fun showAutoPick(status: com.github.kr328.clash.design.custom.AutoPickStatus?) { // CUSTOM #185
        withContext(Dispatchers.Main) {
            autoPickTab.show(context, binding.tabLayoutView, status)
        }
    }

    suspend fun updateGroup(
        position: Int,
        proxies: List<Proxy>,
        selectable: Boolean,
        parent: ProxyState,
        links: Map<String, ProxyState>
    ) {
        adapter.updateAdapter(position, proxies, selectable, parent, links)

        adapter.states[position].urlTesting = false

        updateUrlTestButtonStatus()

        withContext(Dispatchers.Main) { selectedScroll.locate(position) } // CUSTOM #186
    }

    // CUSTOM #1: refresh only the card whose IPs were just tested (whole group if the list no longer lines up)
    suspend fun updateTestedNode(
        position: Int,
        name: String,
        proxies: List<Proxy>,
        selectable: Boolean,
        parent: ProxyState,
        links: Map<String, ProxyState>
    ) {
        val replaced = withContext(Dispatchers.Main) {
            ipTest.replace(position, name, proxies, parent)
        }

        if (!replaced) adapter.updateAdapter(position, proxies, selectable, parent, links)
    }

    // CUSTOM #1: stop the spinner of a card whose test ended without a refresh
    fun endNodeIpTest(position: Int, name: String) {
        ipTest.end(position, name)
    }

    suspend fun requestRedrawVisible() {
        withContext(Dispatchers.Main) {
            adapter.requestRedrawVisible()
        }
    }

    // CUSTOM #188: pinned names shared by all pages; only cards that change are bound again
    private val pins = HashSet<String>()
    private val pinCards = ArrayList<ProxyAdapter>()

    suspend fun setPins(names: Set<String>) = withContext(Dispatchers.Main) {
        val changed = (pins - names) + (names - pins)
        pins.clear()
        pins.addAll(names)
        pinCards.forEach { it.refresh(changed) }
    }

    suspend fun setPinned(name: String, pinned: Boolean) = withContext(Dispatchers.Main) {
        if (pinned) pins.add(name) else pins.remove(name)
        pinCards.forEach { it.refresh(setOf(name)) }
    }

    suspend fun showModeSwitchTips() {
        withContext(Dispatchers.Main) {
            Toast.makeText(context, R.string.mode_switch_tips, Toast.LENGTH_LONG).show()
        }
    }

    init {
        binding.self = this

        binding.activityBarLayout.applyFrom(context)

        binding.menuView.setOnClickListener {
            menu.show()
        }

        // CUSTOM (CUSTOM.md #169): open the carrier-to-selector mapping page.
        androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.carrierSwitchView, context.getString(R.string.carrier_switch_title))
        androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.proxyIpSourceView, context.getString(R.string.proxy_ip_source_title))
        binding.proxyIpSourceView.setOnClickListener {
            context.startActivity(
                Intent().setClassName(context, "com.github.kr328.clash.custom.ProxyIpSourceActivity")
            )
        }
        androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.urlTestView, context.getString(R.string.delay_test))
        androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.menuView, context.getString(R.string.more))
        binding.carrierSwitchView.setOnClickListener {
            context.startActivity(
                Intent().setClassName(context, "com.github.kr328.clash.custom.CarrierSwitchActivity")
            )
        }

        if (groupNames.isEmpty()) {
            binding.emptyView.visibility = View.VISIBLE

            binding.urlTestView.visibility = View.GONE
            binding.tabLayoutView.visibility = View.GONE
            binding.elevationView.visibility = View.GONE
            binding.pagesView.visibility = View.GONE
            binding.urlTestFloatView.visibility = View.GONE
        } else {
            binding.urlTestFloatView.supportImageTintList = ColorStateList.valueOf(
                context.resolveThemedColor(com.google.android.material.R.attr.colorOnPrimary)
            )

            binding.pagesView.apply {
                adapter = ProxyPageAdapter(
                    surface,
                    config,
                    List(groupNames.size) { index ->
                        ipTest.add(ProxyAdapter(config) { name ->
                            requests.trySend(Request.Select(index, name))
                        }).also { card -> // CUSTOM #188
                            card.pinClicked = { name -> requests.trySend(Request.TogglePin(name)) }
                            card.pins = pins
                            pinCards.add(card)
                        }
                    }
                ) {
                    if (it == currentItem)
                        updateUrlTestButtonStatus()
                }

                registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageScrollStateChanged(state: Int) {
                        horizontalScrolling = state != ViewPager2.SCROLL_STATE_IDLE

                        updateUrlTestButtonStatus()

                        if (!horizontalScrolling) selectedScroll.locate(currentItem) // CUSTOM #186
                    }

                    override fun onPageSelected(position: Int) {
                        uiStore.proxyLastGroup = groupNames[position]
                        requests.trySend(Request.ShowCountry(position)) // CUSTOM #1
                        post { selectedScroll.locate(position) } // CUSTOM #186: page changed without animation
                    }
                })
            }

            TabLayoutMediator(binding.tabLayoutView, binding.pagesView) { tab, index ->
                tab.text = groupNames[index]
            }.attach()

            // CUSTOM #186: tapping the shown group's tab
            binding.tabLayoutView.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) = Unit
                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = selectedScroll.reselect(tab.position)
            })

            val initialPosition = groupNames.indexOf(uiStore.proxyLastGroup)

            binding.pagesView.post {
                if (initialPosition > 0)
                    binding.pagesView.setCurrentItem(initialPosition, false)
            }
        }
    }

    fun requestUrlTesting() {
        urlTesting = true

        requests.trySend(Request.UrlTest(binding.pagesView.currentItem))

        updateUrlTestButtonStatus()
    }

    private fun updateUrlTestButtonStatus() {
        if (verticalBottomScrolled || horizontalScrolling || urlTesting) {
            binding.urlTestFloatView.hide()
        } else {
            binding.urlTestFloatView.show()
        }

        if (urlTesting) {
            binding.urlTestView.visibility = View.GONE
            binding.urlTestProgressView.visibility = View.VISIBLE
        } else {
            binding.urlTestView.visibility = View.VISIBLE
            binding.urlTestProgressView.visibility = View.GONE
        }
    }
}