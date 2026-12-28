package com.github.kr328.clash.design.custom

// CUSTOM (CUSTOM.md #55): "address:port" of a node card row; IPv6 is bracketed so the port stays readable.
object IpAddressText {
    fun of(ip: String, port: String): String = when {
        port.isEmpty() -> ip
        ip.indexOf(':') >= 0 -> "[$ip]:$port"
        else -> "$ip:$port"
    }
}
