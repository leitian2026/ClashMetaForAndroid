package com.github.kr328.clash.service.custom

import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import java.util.UUID

/**
 * CUSTOM (#185): the core remembers the node of an automatic group and changes it when that node fails. A stored
 * selection would be applied again at the next load and undo the change, so none is kept for these groups.
 */
internal object AutoGroupSelection {
    fun isAuto(group: String): Boolean {
        val type = Clash.queryGroup(group, ProxySort.Default).type

        return type == "URLTest" || type == "Fallback"
    }

    fun store(uuid: UUID, group: String, node: String) {
        if (isAuto(group)) {
            SelectionDao().removeSelected(uuid, group)
        } else {
            SelectionDao().setSelected(Selection(uuid, group, node))
        }
    }
}
