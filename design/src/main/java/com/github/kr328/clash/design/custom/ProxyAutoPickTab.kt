package com.github.kr328.clash.design.custom

import android.content.Context
import com.google.android.material.tabs.TabLayout

// CUSTOM (CUSTOM.md #185): the tab of the group being tested says so; its name comes back afterwards.
class ProxyAutoPickTab(private val names: List<String>) {
    private var marked = -1

    fun show(context: Context, tabs: TabLayout, status: AutoPickStatus?) {
        val index = status?.let { names.indexOf(it.group) } ?: -1

        if (marked >= 0 && marked != index) tabs.getTabAt(marked)?.text = names[marked]
        marked = index
        if (status != null && index >= 0) tabs.getTabAt(index)?.text = status.text(context)
    }
}
