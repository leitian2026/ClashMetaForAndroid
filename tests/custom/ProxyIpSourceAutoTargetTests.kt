package custom

import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyServerScanner

fun proxyIpSourceAutoTargetTests() {
    val scan = ProxyServerScanner.scan(
        """
proxies:
  - name: "Selected"
    server: selected.example.org
  - name: "Empty"
    server: ""
""".trimIndent()
    )
    check(ProxyIpSourceAutoTarget.resolve("Selected", scan) == "selected.example.org")
    check(ProxyIpSourceAutoTarget.resolve("missing", scan) == null)
    check(ProxyIpSourceAutoTarget.resolve("Empty", scan) == null)
    check(ProxyIpSourceAutoTarget.resolve(null, scan) == null)
}
