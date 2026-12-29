package com.github.kr328.clash.service.custom

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** CUSTOM (CUSTOM.md #168, not upstream): why one network identity provider gave no answer. Only built when a lookup ran. */
object NetworkFailureReason {
    private const val MAX_DETAIL = 160
    private const val MAX_SNIPPET = 80

    fun of(error: Throwable): String {
        val message = oneLine(error.message.orEmpty(), MAX_DETAIL)
        val kind = when {
            "EPERM" in message -> "系统拒绝访问网络（EPERM，常见原因是 VPN 不允许应用绕过）"
            error is SocketTimeoutException -> "超时"
            error is UnknownHostException -> "DNS 解析失败"
            error is SSLException -> "TLS/证书错误"
            error is ConnectException -> "连接失败"
            else -> "请求出错"
        }
        val name = error.javaClass.simpleName
        return if (message.isEmpty()) "$kind [$name]" else "$kind [$name: $message]"
    }

    fun http(code: Int, location: String?): String {
        val target = oneLine(location.orEmpty(), MAX_SNIPPET)
        return if (target.isEmpty()) "HTTP $code" else "HTTP $code，跳转到 $target"
    }

    fun unparsed(body: String): String {
        val snippet = oneLine(body, MAX_SNIPPET)
        return if (snippet.isEmpty()) "返回内容为空" else "返回内容无法解析：$snippet"
    }

    /** The text after the provider's name when it gave no answer. */
    fun outcome(reason: String, timedOut: Boolean, bindFailed: Boolean): String = when {
        bindFailed -> join("网络绑定失败", reason)
        reason.isNotEmpty() -> reason
        timedOut -> "超时"
        else -> "无有效结果"
    }

    private fun join(head: String, reason: String) = if (reason.isEmpty()) head else "$head：$reason"

    private fun oneLine(text: String, max: Int): String {
        val line = text.replace(Regex("\\s+"), " ").trim()
        return if (line.length > max) line.take(max) + "…" else line
    }
}
