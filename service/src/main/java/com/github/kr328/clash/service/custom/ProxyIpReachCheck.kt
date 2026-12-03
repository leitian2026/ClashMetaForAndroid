package com.github.kr328.clash.service.custom

import android.content.Context
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import com.github.kr328.clash.service.util.importedDir
import org.json.JSONObject
import java.io.File

/**
 * #180: the pre-apply reachability check (the rule's switch, off by default). Like [ProxyIpPreResolver] it runs before
 * the apply lock is taken, so slow tests never block saving, previewing or other runs. It asks the core, one IP at a
 * time, whether the IP works through the node ("reach" mode: at most two light tries); the answer goes to the locked
 * planning step as a [ProxyIpReachResult]. Best effort: when the check cannot be made (core not loaded, no network, the
 * node is not in the loaded config, any failure) nothing is returned and the locked step writes nothing.
 */
internal object ProxyIpReachCheck {
    private const val QUERY_TIMEOUT_MS = 15_000L // the core's own limit is about six seconds
    private val checkLock = Any() // one check at a time: the tests are network requests

    /** What the plan of the run would write, with the stamps of the files it was built from. */
    class Probe(val chosen: Map<String, List<String>>, val targetText: String, val key: ProxyIpReachResult.Key)

    fun forRule(context: Context, rule: ProxyIpSourceRule, manual: Boolean, resolved: ProxyIpPreResolved): ProxyIpPreResolved {
        if (!rule.reachCheck || !CoreLoadedState.isLoaded || !ProxyIpNetworkState.online) return ProxyIpPreResolved.NONE
        return try {
            synchronized(checkLock) { check(context, rule, manual, resolved) }
        } catch (_: Exception) {
            ProxyIpPreResolved.NONE
        }
    }

    private fun check(context: Context, rule: ProxyIpSourceRule, manual: Boolean, resolved: ProxyIpPreResolved): ProxyIpPreResolved {
        val targetFile = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
        var last: Probe? = null
        fun verdict(key: String, ip: String): ProxyIpReachLoop.Verdict {
            val probe = last ?: return ProxyIpReachLoop.Verdict.UNTESTABLE
            return ask(rule, targetFile, probe, key, ip)
        }
        val outcome = ProxyIpReachLoop.run(
            rule.lastWrittenIps,
            { excluded -> ProxyIpSourceApplier.reachProbe(context, rule, manual, resolved, excluded)?.also { last = it }?.chosen },
            { key, ip -> verdict(key, ip) },
        )
        val probe = last ?: return ProxyIpPreResolved.NONE
        if (outcome.status != ProxyIpReachLoop.Status.DONE && outcome.status != ProxyIpReachLoop.Status.CAPPED) return ProxyIpPreResolved.NONE
        val result = ProxyIpReachResult(
            probe.key, outcome.excluded, outcome.tested, outcome.failed,
            capped = outcome.status == ProxyIpReachLoop.Status.CAPPED,
        )
        return ProxyIpPreResolved(reach = listOf(result))
    }

    private fun ask(rule: ProxyIpSourceRule, targetFile: File, probe: Probe, key: String, ip: String): ProxyIpReachLoop.Verdict {
        // The scan of exactly the text the plan was built from (cached while the file is unchanged).
        val scan = ProxyIpSourceCaches.scans.getForText(targetFile, probe.targetText, ::readText).scan
        val node = ProxyIpReachLoop.testNode(rule, key, scan) ?: return ProxyIpReachLoop.Verdict.UNTESTABLE
        val request = JSONObject()
            .put("kind", "ip")
            .put("mode", "reach")
            .put("node", node)
            .put("ips", ip)
            .toString()
        val answer = ProxyIpResolveGuard.runWithTimeout(QUERY_TIMEOUT_MS, {}) {
            CustomConnections.query(CustomConnections.SORT_CHECK, request)
        } ?: return ProxyIpReachLoop.Verdict.UNTESTABLE
        val report = IpTestReport.parse(answer)
        val row = report.rows.firstOrNull()
        return when {
            report.error.isNotEmpty() || row == null -> ProxyIpReachLoop.Verdict.UNTESTABLE
            row.ok -> ProxyIpReachLoop.Verdict.PASS
            else -> ProxyIpReachLoop.Verdict.FAIL
        }
    }

    private fun readText(file: File): String? = try {
        file.readText(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
