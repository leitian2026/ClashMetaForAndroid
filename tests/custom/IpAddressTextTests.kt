package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.IpAddressText

object IpAddressTextTests {
    fun run() {
        check(IpAddressText.of("1.2.3.4", "443") == "1.2.3.4:443", "IpAddressText IPv4")
        check(IpAddressText.of("2606:4700::1", "8443") == "[2606:4700::1]:8443", "IpAddressText IPv6")
        check(IpAddressText.of("1.2.3.4", "") == "1.2.3.4", "IpAddressText without port")
    }
}
