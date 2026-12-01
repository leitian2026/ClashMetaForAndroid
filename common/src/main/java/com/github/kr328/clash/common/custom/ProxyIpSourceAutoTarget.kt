package com.github.kr328.clash.common.custom

/** #180: resolve the currently selected proxy node name to its server value in the target YAML. */
object ProxyIpSourceAutoTarget {
    fun resolve(selectedName: String?, scan: ProxyServerScanner.Result): String? {
        val name = selectedName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return scan.nodes.firstOrNull { it.name == name }?.server?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
}
