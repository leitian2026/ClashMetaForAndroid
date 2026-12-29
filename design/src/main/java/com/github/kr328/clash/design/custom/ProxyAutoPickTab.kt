package com.github.kr328.clash.design.custom

import android.content.Context
import com.google.android.material.tabs.TabLayout

// CUSTOM (CUSTOM.md #185): the tabs of the groups being tested say so; their names come back afterwards.
class ProxyAutoPickTab(private val names: List<String>) {
    private var marked = emptyMap<Int, String>() // tab index -> text now shown

    fun show(context: Context, tabs: TabLayout, status: AutoPickStatus?) {
        val next = HashMap<Int, String>()

        status?.items?.forEach {
            val index = names.indexOf(it.group)
            if (index >= 0) next[index] = it.text(context)
        }

        marked.keys.forEach { if (it !in next) tabs.getTabAt(it)?.text = names[it] }
        next.forEach { (index, text) -> if (marked[index] != text) tabs.getTabAt(index)?.text = text }
        marked = next
    }
}
