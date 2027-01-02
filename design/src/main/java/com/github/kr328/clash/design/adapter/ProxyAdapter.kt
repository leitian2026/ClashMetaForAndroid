package com.github.kr328.clash.design.adapter

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.design.component.ProxyView
import com.github.kr328.clash.design.component.ProxyViewConfig
import com.github.kr328.clash.design.component.ProxyViewState
import com.github.kr328.clash.design.custom.bindIpTest

class ProxyAdapter(
    private val config: ProxyViewConfig,
    private val clicked: (String) -> Unit,
) : RecyclerView.Adapter<ProxyAdapter.Holder>() {
    class Holder(val view: ProxyView) : RecyclerView.ViewHolder(view)

    var selectable: Boolean = false
    var states: List<ProxyViewState> = emptyList()

    // CUSTOM #1: the per-card lightning button: click callback and the nodes being tested right now
    var ipTestClicked: ((String) -> Unit)? = null
    val ipTesting = HashSet<String>()

    var pinClicked: ((String) -> Unit)? = null // CUSTOM #188: long press on a card
    var pins: Set<String> = emptySet() // CUSTOM #188

    fun refresh(names: Set<String>) { // CUSTOM #188
        if (names.isEmpty()) return
        states.forEachIndexed { index, item -> if (item.proxy.name in names) notifyItemChanged(index) }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(ProxyView(config.context, config))
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val current = states[position]

        holder.view.apply {
            state = current
            current.pinned = current.proxy.name in pins // CUSTOM #188

            setOnClickListener {
                clicked(current.proxy.name)
            }

            setOnLongClickListener { // CUSTOM #188
                pinClicked?.invoke(current.proxy.name)
                pinClicked != null
            }

            bindIpTest(current.proxy.name, ipTestClicked, ipTesting.contains(current.proxy.name)) // CUSTOM #1

            val isSelector = selectable

            isFocusable = isSelector
            isClickable = isSelector

            current.update(true)
        }
    }

    override fun getItemCount(): Int {
        return states.size
    }
}
