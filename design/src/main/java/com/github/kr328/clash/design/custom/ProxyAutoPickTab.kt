package com.github.kr328.clash.design.custom

import android.content.Context
import com.google.android.material.tabs.TabLayout

// CUSTOM (CUSTOM.md #185): the tabs of the groups being tested say so instead of their names, which come back
// afterwards. A marked tab keeps at least its former width, so its neighbours stay put.
class ProxyAutoPickTab(private val names: List<String>) {
    private var marked = emptyMap<Int, String>() // tab index -> text now shown

    private val minWidths = HashMap<Int, Int>() // tab index -> minimum width before it was held

    fun show(context: Context, tabs: TabLayout, status: AutoPickStatus?) {
        val next = HashMap<Int, String>()

        status?.items?.forEach {
            val index = names.indexOf(it.group)
            if (index >= 0) next[index] = it.tabText(context)
        }

        marked.keys.forEach { if (it !in next) restore(tabs, it) }
        next.forEach { (index, text) ->
            if (marked[index] != text) {
                tabs.getTabAt(index)?.let {
                    hold(index, it)
                    it.text = text
                }
            }
        }
        marked = next
    }

    private fun hold(index: Int, tab: TabLayout.Tab) {
        val width = tab.view.width
        if (index in minWidths || width <= 0) return

        minWidths[index] = tab.view.minimumWidth
        tab.view.minimumWidth = width
    }

    private fun restore(tabs: TabLayout, index: Int) {
        val tab = tabs.getTabAt(index) ?: return

        minWidths.remove(index)?.let { tab.view.minimumWidth = it }
        tab.text = names[index]
    }
}
