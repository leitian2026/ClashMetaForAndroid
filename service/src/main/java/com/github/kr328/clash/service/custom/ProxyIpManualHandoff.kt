package com.github.kr328.clash.service.custom

/**
 * #180: the domain resolution of the last manual preview, kept for the next manual apply of the same target, so what
 * "立即应用" writes is what the preview showed and the domains are not resolved twice. Used once and dropped; only a
 * complete resolution (no failed, skipped or unresolved domain) is kept, so an apply after a failed preview resolves
 * again. The resolution is checked against the current source stamp and domains when it is used (see
 * [ProxyIpPreResolved.take]); a changed source or rule resolves again. Nothing is persisted. No Android dependency.
 */
internal class ProxyIpManualHandoff {
    private var targetUuid = ""
    private var held: ProxyIpPreResolved? = null

    @Synchronized
    fun put(target: String, pre: ProxyIpPreResolved) {
        if (pre.complete) {
            targetUuid = target
            held = pre
        } else if (targetUuid == target) {
            held = null
        }
    }

    /** The held resolution of [target], once; null when nothing is held for it. */
    @Synchronized
    fun take(target: String): ProxyIpPreResolved? {
        if (targetUuid != target) return null
        return held.also { held = null }
    }

    @Synchronized
    fun clear() {
        held = null
    }
}
