package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.common.custom.ProxyServerScanner

/** Rewrites an existing numeric port or inserts a missing port into only the selected proxy node. */
object ProxyIpPortRewrite {
    data class Result(val text: String?, val changes: List<String>, val error: String? = null)

    fun apply(
        text: String,
        nodes: List<ProxyServerScanner.Node>,
        ports: Map<String, String>,
    ): Result {
        val replacements = ArrayList<ProxyIpTextRewrite.Replacement>()
        val changes = ArrayList<String>()
        nodes.forEach { node ->
            val next = ports[node.name] ?: return@forEach
            if (node.portKeyCount > 1) {
                return Result(null, emptyList(), "目标节点 ${node.name} 存在重复的 port 键")
            }
            if (node.portKeyCount == 1) {
                val current = node.port
                    ?: return Result(null, emptyList(), "目标节点 ${node.name} 的 port 值无法读取（可能是别名或锚点）")
                if (current.toIntOrNull() == null) {
                    return Result(null, emptyList(), "目标节点 ${node.name} 的 port 不是数字")
                }
                if (node.portStart < 0 || node.portEnd <= node.portStart || node.portEnd > text.length) {
                    return Result(null, emptyList(), "目标节点 ${node.name} 的 port 文本位置无效")
                }
                if (current == next) return@forEach
                replacements += ProxyIpTextRewrite.Replacement(node.portStart, node.portEnd, next)
                changes += "${node.name}: port ${current} → $next"
            } else {
                val start = node.portInsertStart
                if (start < 0 || start > text.length || node.portInsertPrefix.isEmpty()) {
                    return Result(null, emptyList(), "目标节点 ${node.name} 无法安全确定 port 插入位置")
                }
                replacements += ProxyIpTextRewrite.Replacement(
                    start, start, node.portInsertPrefix + next + node.portInsertSuffix,
                )
                changes += "${node.name}: 补写 port $next"
            }
        }
        val updated = ProxyIpTextRewrite.replaceServerValues(text, replacements)
            ?: return Result(null, emptyList(), "目标 port 文本位置无效")
        return Result(updated, changes)
    }
}
