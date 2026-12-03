package com.github.kr328.clash.service.custom

import com.github.kr328.clash.common.custom.ProxyServerScanner
import java.security.MessageDigest

/**
 * #180: a fingerprint of the part of a source config that decides which domains are resolved and which IPs are
 * candidates: every node's name, server and port in order, plus the number of unreadable nodes. Two updates with the
 * same fingerprint ask the core for the same domains. No Android dependency.
 */
internal object ProxyIpSourceFingerprint {
    fun of(scan: ProxyServerScanner.Result): String {
        val digest = MessageDigest.getInstance("SHA-1")
        scan.nodes.forEach { node ->
            digest.update((node.name + "\u0000" + node.server + "\u0000" + (node.port ?: "") + "\n").toByteArray(Charsets.UTF_8))
        }
        digest.update(("u" + scan.unreadable.size).toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
