package custom

import com.github.kr328.clash.common.custom.ProxyIpNodeCountries
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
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

    val sameName = rule("node-a", mapOf("node-a" to setOf("US")))
    val samePlan = ProxyIpSourceAutoTarget.planningRule(sameName, "node-a", setOf("US"))
    check(samePlan.hostsDomain == "node-a")
    check(samePlan.nodeCountries["node-a"] == setOf("US"))

    val differentName = rule("node-a", mapOf("node-a" to setOf("JP")))
    val differentPlan = ProxyIpSourceAutoTarget.planningRule(differentName, "server.example", setOf("JP"))
    check(differentPlan.hostsDomain == "server.example")
    check(differentPlan.nodeCountries["server.example"] == setOf("JP"))

    val inherited = rule("node-inherited", emptyMap(), selected = listOf("DE", "FR"))
    // the rule's own selectedCountries are never a fallback: the caller passes the node's countries
    val inheritedPlan = ProxyIpSourceAutoTarget.planningRule(inherited, "shared.example", ProxyIpNodeCountries.countriesFor(inherited, "node-inherited"))
    check(inheritedPlan.nodeCountries["shared.example"] == emptySet<String>())

    val firstNode = rule("node-one", mapOf("node-one" to setOf("US"), "node-two" to setOf("JP")))
    val secondNode = rule("node-two", mapOf("node-one" to setOf("US"), "node-two" to setOf("JP")))
    check(ProxyIpSourceAutoTarget.planningRule(firstNode, "same.example", setOf("US")).nodeCountries["same.example"] == setOf("US"))
    check(ProxyIpSourceAutoTarget.planningRule(secondNode, "same.example", setOf("JP")).nodeCountries["same.example"] == setOf("JP"))

    val original = rule("node-a", mapOf("node-a" to setOf("US")))
    val planned = original.copy(
        hostsDomain = "server.example",
        nodeCountries = mapOf("server.example" to setOf("JP")),
        lastWrittenIps = mapOf("US" to listOf("1.1.1.1")),
        hostsOriginalEntry = "original",
        pendingRerun = "pending",
    )
    val kept = ProxyIpSourceAutoTarget.keepSelected(planned, original)
    check(kept.hostsDomain == "node-a")
    check(kept.nodeCountries == original.nodeCountries)
    check(kept.lastWrittenIps == planned.lastWrittenIps)
    check(kept.hostsOriginalEntry == "original")
    check(kept.pendingRerun == "pending")

    check(ProxyIpSourceAutoTarget.isIpLiteral("1.2.3.4"))
    check(ProxyIpSourceAutoTarget.isIpLiteral(" 104.16.0.1 "))
    check(ProxyIpSourceAutoTarget.isIpLiteral("2606:4700::1111"))
    check(ProxyIpSourceAutoTarget.isIpLiteral("[2606:4700::1111]"))
    check(ProxyIpSourceAutoTarget.isIpLiteral("fe80::1%eth0"))
    check(ProxyIpSourceAutoTarget.isIpLiteral("::ffff:1.2.3.4"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("node.example.org"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("1.2.3.4.example.org"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("1.2.3"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("256.1.1.1"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("a:b"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral("host:443"))
    check(!ProxyIpSourceAutoTarget.isIpLiteral(""))

    val server = original.copy(mode = ProxyIpSourceRule.Mode.Server)
    check(ProxyIpSourceAutoTarget.keepSelected(planned, server) === planned)
}

private fun rule(
    selectedName: String,
    nodeCountries: Map<String, Set<String>>,
    selected: List<String> = listOf("CA"),
) = ProxyIpSourceRule(
    sourceUuid = "source-auto-target-test",
    targetUuid = "target-auto-target-test",
    mode = ProxyIpSourceRule.Mode.Hosts,
    selectedCountries = selected,
    nodeCountries = nodeCountries,
    hostsDomain = selectedName,
)
