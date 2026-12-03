package com.github.kr328.clash.service.custom

/**
 * #180: whether the network below the VPN is available, as last reported by NetworkRetest. It starts as "available",
 * so without a report nothing changes: the feature behaves as before. No Android dependency.
 */
internal object ProxyIpNetworkState {
    @Volatile
    var online: Boolean = true
        private set

    /** Records the state; returns true when the network has just come back (it was gone before). */
    @Synchronized
    fun update(nowOnline: Boolean): Boolean {
        val restored = !online && nowOnline
        online = nowOnline
        return restored
    }
}
