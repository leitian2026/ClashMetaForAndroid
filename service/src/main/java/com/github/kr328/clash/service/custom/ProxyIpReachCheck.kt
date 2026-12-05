package com.github.kr328.clash.service.custom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.compat.registerReceiverCompat
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.IpTestReport
import com.github.kr328.clash.service.util.importedDir
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/**
 * #180: the pre-apply reachability check (the rule's switch, off by default). Like [ProxyIpPreResolver] it runs before
 * the apply lock is taken, so slow tests never block saving, previewing or other runs. It asks the core, one IP at a
 * time (a few at once), whether the IP works through the node ("reach" mode: at most two light tries, with the port
 * that would be written); the answer goes to the locked planning step as a [ProxyIpReachResult]. When the check cannot
 * be made (core not loaded, no network, screen off on an automatic run, node unknown to the core, no answer) the result
 * says why and the locked step writes nothing. The check runs only when an IP is to be written that was not written
 * before (a manual run also tests the kept ones), so a run with nothing to test costs nothing.
 */
internal object ProxyIpReachCheck {
    private const val QUERY_TIMEOUT_MS = 15_000L // the core's own limit is about six seconds
    private val checkLock = Any() // one check at a time: the tests are network requests

    /** IPs that failed lately (see [ProxyIpReachMemory]); cleared when the network changes and on every manual run. */
    val failures = ProxyIpReachMemory()

    /** What the plan of the run would write, the port per key (when ports are written too) and the stamps of the files it was built from. */
    class Probe(val chosen: Map<String, List<String>>, val ports: Map<String, String>, val targetText: String, val key: ProxyIpReachResult.Key)

    @Volatile private var waitingForScreen = false

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            stopWaitingForScreen(context)
            ProxyIpSourceRerun.onScreenOnAsync(context.applicationContext)
        }
    }

    fun forRule(context: Context, rule: ProxyIpSourceRule, manual: Boolean, resolved: ProxyIpPreResolved): ProxyIpPreResolved {
        if (!rule.reachCheck) return ProxyIpPreResolved.NONE
        return try {
            synchronized(checkLock) { check(context, rule, manual, resolved) }
        } catch (_: Exception) {
            ProxyIpPreResolved.NONE
        }
    }

    private fun check(context: Context, rule: ProxyIpSourceRule, manual: Boolean, resolved: ProxyIpPreResolved): ProxyIpPreResolved {
        val targetFile = context.importedDir.resolve(rule.targetUuid + "/config.yaml")
        var last: Probe? = null
        var missingNode = ""
        // A manual run is the user looking: the IPs kept from the last write are tested too.
        val previous: Map<String, List<String>> = if (manual) emptyMap() else rule.lastWrittenIps
        val ports = ProxyIpReachLoop.PortView(
            { key, ip -> last?.ports?.get(key).orEmpty().let { port -> if (port.isEmpty()) ip else "$ip:$port" } },
            { key -> last?.let { portMoved(rule, targetFile, it, key) } == true },
        )
        val outcome = ProxyIpReachLoop.runWith(
            previous,
            { excluded -> ProxyIpSourceApplier.reachProbe(context, rule, manual, resolved, excluded)?.also { last = it }?.chosen },
            ports,
            { chunk ->
                val probe = last
                if (probe == null) chunk.map { ProxyIpReachLoop.Verdict.BLOCKED_NO_ANSWER }
                else testAll(context, rule, manual, targetFile, probe, chunk) { missingNode = it }
            },
        )
        val probe = last ?: return ProxyIpPreResolved.NONE
        if (outcome.status == ProxyIpReachLoop.Status.PLAN_FAILED) return ProxyIpPreResolved.NONE
        val result = ProxyIpReachResult(
            probe.key, outcome.excluded, outcome.tested, outcome.failed,
            capped = outcome.status == ProxyIpReachLoop.Status.CAPPED,
            remembered = outcome.remembered,
            blocked = if (outcome.status == ProxyIpReachLoop.Status.UNTESTABLE) outcome.blocker else null,
            detail = missingNode,
        )
        return ProxyIpPreResolved(reach = listOf(result))
    }

    /** True when the plan writes [key] with another port than its target node carries now: the IPs written before must be tested again with the new port. */
    private fun portMoved(rule: ProxyIpSourceRule, targetFile: File, probe: Probe, key: String): Boolean {
        val port = probe.ports[key].orEmpty()
        if (port.isEmpty()) return false
        val scan = ProxyIpSourceCaches.scans.getForText(targetFile, probe.targetText, ::readText).scan
        val node = ProxyIpReachLoop.testNode(rule, key, scan) ?: return false
        val current = scan.nodes.firstOrNull { it.name == node }?.port?.trim().orEmpty()
        return current.isNotEmpty() && current != port
    }

    /** Why nothing can be asked right now, or null. A manual run never waits for the screen. */
    private fun environmentBlocker(context: Context, manual: Boolean): ProxyIpReachLoop.Verdict? = when {
        !CoreLoadedState.isLoaded -> ProxyIpReachLoop.Verdict.BLOCKED_CORE
        !ProxyIpNetworkState.online -> ProxyIpReachLoop.Verdict.BLOCKED_OFFLINE
        !manual && context.getSystemService<PowerManager>()?.isInteractive == false -> ProxyIpReachLoop.Verdict.BLOCKED_SCREEN
        else -> null
    }

    private fun testAll(
        context: Context, rule: ProxyIpSourceRule, manual: Boolean, targetFile: File, probe: Probe,
        chunk: List<Pair<String, String>>, onMissing: (String) -> Unit,
    ): List<ProxyIpReachLoop.Verdict> {
        val blocker = environmentBlocker(context, manual)
        if (blocker != null) {
            if (blocker == ProxyIpReachLoop.Verdict.BLOCKED_SCREEN) waitForScreen(context)
            return chunk.map { blocker }
        }
        // The scan of exactly the text the plan was built from (cached while the file is unchanged).
        val scan = ProxyIpSourceCaches.scans.getForText(targetFile, probe.targetText, ::readText).scan
        val tasks = chunk.map { (key, ip) ->
            val task = FutureTask(Callable { ask(rule, scan, probe, key, ip, onMissing) })
            thread(name = "custom-proxy-ip-reach", isDaemon = true) { task.run() }
            task
        }
        return tasks.map { it.get() }
    }

    private fun ask(
        rule: ProxyIpSourceRule, scan: ProxyServerScanner.Result, probe: Probe, key: String, ip: String, onMissing: (String) -> Unit,
    ): ProxyIpReachLoop.Verdict {
        val node = ProxyIpReachLoop.testNode(rule, key, scan) ?: return ProxyIpReachLoop.Verdict.BLOCKED_NO_NODE
        val port = probe.ports[key].orEmpty()
        val memoryKey = ProxyIpReachMemory.key(node, ip, port)
        if (failures.isFailed(memoryKey)) return ProxyIpReachLoop.Verdict.FAIL_KNOWN
        val request = JSONObject()
            .put("kind", "ip")
            .put("mode", "reach")
            .put("node", node)
            .put("ips", ip)
            .put("ports", port)
            .toString()
        return try {
            val answer = ProxyIpResolveGuard.runWithTimeout(QUERY_TIMEOUT_MS, {}) {
                CustomConnections.query(CustomConnections.SORT_CHECK, request)
            } ?: return ProxyIpReachLoop.Verdict.BLOCKED_NO_ANSWER
            val report = IpTestReport.parse(answer)
            val row = report.rows.firstOrNull()
            when {
                report.error == "node not found" -> {
                    onMissing(node)
                    ProxyIpReachLoop.Verdict.BLOCKED_NODE_MISSING
                }
                report.error.isNotEmpty() || row == null -> ProxyIpReachLoop.Verdict.BLOCKED_NO_ANSWER
                row.ok -> ProxyIpReachLoop.Verdict.PASS
                else -> {
                    failures.markFailed(memoryKey)
                    ProxyIpReachLoop.Verdict.FAIL
                }
            }
        } catch (_: Exception) {
            ProxyIpReachLoop.Verdict.BLOCKED_NO_ANSWER
        }
    }

    /** An automatic run found the screen off: the receiver exists only until the screen turns on, then the marked runs are redone. */
    @Synchronized
    private fun waitForScreen(context: Context) {
        if (waitingForScreen) return
        try {
            context.applicationContext.registerReceiverCompat(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
            waitingForScreen = true
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun stopWaitingForScreen(context: Context) {
        if (!waitingForScreen) return
        waitingForScreen = false
        try {
            context.applicationContext.unregisterReceiver(screenOn)
        } catch (_: Exception) {
        }
    }

    private fun readText(file: File): String? = try {
        file.readText(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
