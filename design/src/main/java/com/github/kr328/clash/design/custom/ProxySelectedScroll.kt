package com.github.kr328.clash.design.custom

import androidx.core.view.doOnNextLayout
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.github.kr328.clash.design.adapter.ProxyPageAdapter
import com.github.kr328.clash.design.component.ProxyPageFactory

// CUSTOM #186: brings the selected card of the shown group into view
class ProxySelectedScroll(
    private val pages: ViewPager2,
    private val adapter: ProxyPageAdapter,
) {
    // once for each time the page is bound, and only if the card is off screen
    fun locate(position: Int) {
        if (position != pages.currentItem) return

        val state = adapter.states[position]
        if (state.located || adapter.adapters[position].states.isEmpty()) return

        val list = pageList(position) ?: return
        state.located = true

        list.doOnPreDraw {
            if (list.adapter !== adapter.adapters[position]) return@doOnPreDraw

            val index = selectedIndex(position)
            if (index >= 0 && !list.shows(index)) scrollTo(list, position, index)
        }
        list.invalidate()
    }

    // tapping the shown group's tab: to the selected card, or to the top when it is already in view
    fun reselect(position: Int) {
        val list = pageList(position) ?: return
        val index = selectedIndex(position)

        list.stopScroll()
        scrollTo(list, position, if (index >= 0 && !list.shows(index)) index else 0)
    }

    private fun pageList(position: Int): RecyclerView? {
        val pager = pages.getChildAt(0) as? RecyclerView ?: return null
        val holder = pager.findViewHolderForAdapterPosition(position) as? ProxyPageFactory.Holder

        return holder?.recyclerView
    }

    private fun selectedIndex(position: Int): Int {
        return adapter.adapters[position].states.indexOfFirst { it.isSelected }
    }

    private fun RecyclerView.shows(index: Int): Boolean {
        val card = layoutManager?.findViewByPosition(index) ?: return false

        return card.top >= paddingTop && card.bottom <= height - paddingBottom
    }

    private fun scrollTo(list: RecyclerView, position: Int, index: Int) {
        val manager = list.layoutManager as? LinearLayoutManager ?: return
        // a third of the way down; the top itself for the first card
        val offset = if (index == 0) 0 else (list.height - list.paddingTop - list.paddingBottom) / 3

        manager.scrollToPositionWithOffset(index, offset)
        // a jump sends no scroll state change, so the floating button is updated here
        list.doOnNextLayout { adapter.syncBottom(list, position) }
    }
}
