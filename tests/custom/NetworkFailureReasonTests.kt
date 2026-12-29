package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.NetworkFailureReason
import java.net.ConnectException
import java.net.SocketException
import java.net.UnknownHostException

object NetworkFailureReasonTests {
    fun run() {
        check(
            NetworkFailureReason.of(UnknownHostException("myip.ipip.net")) == "DNS 解析失败 [UnknownHostException: myip.ipip.net]",
            "networkFailure: dns",
        )
        check(
            NetworkFailureReason.of(SocketException("connect failed: EPERM (Operation not permitted)")).startsWith("系统拒绝访问网络"),
            "networkFailure: eperm",
        )
        check(NetworkFailureReason.of(ConnectException()) == "连接失败 [ConnectException]", "networkFailure: no message")
        check(NetworkFailureReason.http(403, null) == "HTTP 403", "networkFailure: http")
        check(NetworkFailureReason.http(302, "http://a/") == "HTTP 302，跳转到 http://a/", "networkFailure: redirect")
        check(NetworkFailureReason.unparsed(" \n ") == "返回内容为空", "networkFailure: empty body")
        check(NetworkFailureReason.unparsed("x".repeat(100)).endsWith("x…"), "networkFailure: long body cut")
        check(NetworkFailureReason.outcome("", true, false) == "超时", "networkFailure: plain timeout")
        check(NetworkFailureReason.outcome("", false, false) == "无有效结果", "networkFailure: unknown")
        check(NetworkFailureReason.outcome("HTTP 500", false, false) == "HTTP 500", "networkFailure: reason shown")
        check(NetworkFailureReason.outcome("x", false, true) == "网络绑定失败：x", "networkFailure: bind")
    }
}
