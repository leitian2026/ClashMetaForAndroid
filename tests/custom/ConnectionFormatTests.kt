package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.ConnectionFormat

object ConnectionFormatTests {
    fun run() {
        address()
        duration()
        fallbackRule()
    }

    private fun address() {
        check(ConnectionFormat.address("1.2.3.4", "443") == "1.2.3.4:443", "connection address: ipv4 with port")
        check(ConnectionFormat.address("1.2.3.4", "") == "1.2.3.4", "connection address: no port")
        check(ConnectionFormat.address("2001:db8::1", "8443") == "[2001:db8::1]:8443", "connection address: ipv6 with port")
        check(ConnectionFormat.address("2001:db8::1", "") == "2001:db8::1", "connection address: ipv6 without port has no brackets")
        check(ConnectionFormat.address("", "443") == "", "connection address: no ip gives nothing")
    }

    private fun duration() {
        fun f(ms: Long) = ConnectionFormat.duration(ms, "天", "小时", "分", "秒", "")
        fun e(ms: Long) = ConnectionFormat.duration(ms, "d", "h", "m", "s", " ")

        check(f(-1L) == "", "connection duration: negative is empty")
        check(f(0L) == "0秒", "connection duration: zero")
        check(f(999L) == "0秒", "connection duration: under one second")
        check(f(45_000L) == "45秒", "connection duration: seconds")
        check(f(60_000L) == "1分0秒", "connection duration: one minute")
        check(f(192_000L) == "3分12秒", "connection duration: minutes and seconds")
        check(f(3_600_000L) == "1小时0分", "connection duration: one hour drops seconds")
        check(f(3_900_000L) == "1小时5分", "connection duration: hours and minutes")
        check(f(86_400_000L) == "1天0小时", "connection duration: one day")
        check(f(2L * 86_400_000L + 3L * 3_600_000L + 59_000L) == "2天3小时", "connection duration: days and hours")
        check(e(192_000L) == "3m 12s", "connection duration: english units with separator")
    }

    private fun fallbackRule() {
        check(ConnectionFormat.isFallbackRule("Match", ""), "connection rule: Match is the fallback")
        check(ConnectionFormat.isFallbackRule("MATCH", ""), "connection rule: case is ignored")
        check(!ConnectionFormat.isFallbackRule("Match", "x"), "connection rule: a payload means it is not the fallback")
        check(!ConnectionFormat.isFallbackRule("DomainSuffix", "claude.ai"), "connection rule: other rules")
        check(!ConnectionFormat.isFallbackRule("", ""), "connection rule: empty rule")
    }
}
