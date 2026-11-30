package com.github.kr328.clash.common.custom

/** Stable signature for a country candidate pool; candidate order and source-port mapping matter. */
object ProxyIpPoolSignature {
    fun create(ips: List<String>, sourcePorts: Map<String, Set<String>>, applyPort: Boolean): String =
        if (!applyPort) ips.joinToString("|") else ips.joinToString("|") { ip ->
            ip + ":" + sourcePorts[ip].orEmpty().sorted().joinToString(",")
        }

    fun shouldKeepPrevious(
        manual: Boolean,
        previous: List<String>,
        pool: List<String>,
        storedSignature: String?,
        currentSignature: String,
    ): Boolean = !manual && previous.isNotEmpty() && storedSignature != null &&
        storedSignature == currentSignature && previous.all { it in pool }
}
