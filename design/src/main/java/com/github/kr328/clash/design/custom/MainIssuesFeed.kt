package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.common.custom.CarrierSwitchEnabledStore
import com.github.kr328.clash.common.custom.FileStamp
import com.github.kr328.clash.common.custom.IssuesInputKey
import com.github.kr328.clash.common.custom.NetworkIdentitySnapshot
import com.github.kr328.clash.common.custom.NetworkIdentityStore
import com.github.kr328.clash.common.custom.ProxyIpHomeState
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.RenderGate
import com.github.kr328.clash.common.custom.StampedValue
import com.github.kr328.clash.common.custom.UpdateGuardRecord
import com.github.kr328.clash.common.custom.UpdateGuardStore
import com.github.kr328.clash.core.custom.IssuesSnapshot
import com.github.kr328.clash.service.store.ServiceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

// CUSTOM (changes.md #35, CUSTOM.md #53): everything the home-page issues card is built from, read off the main thread
// and only when it changed.
//  - Every small file the card needs (network identity, saved IP rules, carrier-switch switch, update-guard files) is
//    cached under its "name + modified time + length" stamp. The stamp is taken first, so a file that changes while
//    it is being read is just read again next time. A changed file always invalidates its cache; nothing expires by time.
//  - The core's issues text is parsed, and the card redrawn, only when the whole input key differs from what was last
//    drawn; otherwise the last result is returned as is.
// Nothing runs on its own: refresh() is called by the home page's existing fetch / event paths. The home page calls it
// from a single coroutine, so no locking is needed.
class MainIssuesFeed(
    private val context: Context,
    private val cards: MainCustomCards,
) {
    private val identity = StampedValue<NetworkIdentitySnapshot?>()
    private val proxyIpStatus = StampedValue<ProxyIpHomeState?>() // the home rule as the card shows it (time part made on every call)
    private val switchEnabled = StampedValue<Boolean>()
    private val updateGuard = StampedValue<UpdateGuardRecord?>()
    private val gate = RenderGate<IssuesInputKey>()
    private var lastState: IssuesDisplayState.Summary? = null
    private var parsedRaw: String? = null
    private var parsedSnapshot: IssuesSnapshot? = null
    private var parsedFailure: String? = null

    private var lastKey: IssuesInputKey? = null
    private var ageRule: ProxyIpHomeState? = null // what the drawn "how long ago" text was made from
    private var ageMinute = -1L // whole minutes of age that text shows

    private class Built(val key: IssuesInputKey, val summary: IssuesDisplayState.Summary?, val rule: ProxyIpHomeState? = null)

    /**
     * Called by the home page's existing 1 s ticker (MainDesign.tickUptime). A subtraction and a division per call; only when
     * the whole minutes of age changed (once a minute) the one text is rebuilt and the card redrawn. No core call, no file
     * read, no parsing: it works from what refresh() drew last. Does nothing before the first refresh or without a rule.
     */
    suspend fun tickAge() {
        val rule = ageRule?.takeIf { it.appliedAt > 0L } ?: return // a rule that never wrote has no age to show
        val state = lastState ?: return
        val now = System.currentTimeMillis()
        val minute = (now - rule.appliedAt) / 60_000L
        if (minute == ageMinute) return
        ageMinute = minute
        val text = rule.withTime(now)
        if (text == state.proxyIp) return
        val next = state.copy(proxyIp = text)
        withContext(Dispatchers.Main) { cards.setIssues(next) }
        lastState = next
        lastKey?.copy(proxyIpStatus = text.toString())?.let { lastKey = it; gate.rendered(it) }
    }

    /** [raw] is the core's issues text (null when stopped or when asking the core failed with [readFailed]). */
    suspend fun refresh(running: Boolean, raw: String?, readFailed: String?): IssuesDisplayState.Summary {
        val built = withContext(Dispatchers.IO) { build(running, raw, readFailed) }
        val summary = built.summary ?: return checkNotNull(lastState)
        withContext(Dispatchers.Main) { cards.setIssues(summary) }
        lastState = summary
        lastKey = built.key
        ageRule = built.rule
        ageMinute = built.rule?.let { (System.currentTimeMillis() - it.appliedAt) / 60_000L } ?: -1L
        gate.rendered(built.key)
        return summary
    }

    // Runs on the IO dispatcher. Returns summary == null when nothing changed since the last drawing.
    private fun build(running: Boolean, raw: String?, readFailed: String?): Built {
        val identityStamp = NetworkIdentityStore.stamp(context)
        val activeUuid = ServiceStore(context).activeProfile?.toString() // CUSTOM #180: the home card follows the profile in use
        val ruleStamp = ProxyIpSourceStore.ruleStamp(context) + "|" + activeUuid
        val switchStamp = CarrierSwitchEnabledStore.stamp(context)
        val guardFiles = updateGuardFiles()
        val guardStamp = FileStamp.ofAll(guardFiles)
        // CUSTOM #180: the rule file is read only when its stamp changed; the "how long ago" text is rebuilt on every call (a few
        // string operations) and is part of the key, so the card is redrawn exactly when that text changes (about once a minute).
        val proxyIpRaw = proxyIpStatus.get(ruleStamp) {
            ProxyIpSourceStore.forHome(context, activeUuid)?.let { ProxyIpHomeState.of(it, System.currentTimeMillis(), compact = true) } // the profile in use, else a failed rule, else the one written last
        }
        val proxyIp = proxyIpRaw?.withTime(System.currentTimeMillis())
        val key = IssuesInputKey(running, raw, readFailed, identityStamp, ruleStamp, switchStamp, guardStamp, proxyIp?.toString())
        if (lastState != null && !gate.needsRender(key)) return Built(key, null)

        var snapshot: IssuesSnapshot? = null
        var failed = readFailed
        if (raw != null && failed == null) {
            // the same raw text is parsed once, even when only the "how long ago" text made the card redraw
            if (raw == parsedRaw && parsedFailure == null) {
                snapshot = parsedSnapshot
            } else {
                try {
                    snapshot = IssuesSnapshot.parse(raw)
                    parsedRaw = raw
                    parsedSnapshot = snapshot
                    parsedFailure = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    parsedRaw = null
                    parsedSnapshot = null
                    parsedFailure = failed
                }
            }
        }
        val summary = IssuesDisplayState.Summary(
            running = running,
            snapshot = snapshot,
            identity = identity.get(identityStamp) { NetworkIdentityStore.read(context) },
            proxyIp = proxyIp,
            automaticEnabled = switchEnabled.get(switchStamp) { CarrierSwitchEnabledStore.read(context) },
            updateGuard = updateGuard.get(guardStamp) { readUpdateGuard(guardFiles) },
            readFailed = failed,
        )
        return Built(key, summary, proxyIpRaw)
    }

    private fun updateGuardFiles(): List<File> =
        context.filesDir.resolve("custom/update_guard").listFiles()
            ?.filter { it.isFile && it.extension == "json" }.orEmpty()

    // the newest warning that was not ignored
    private fun readUpdateGuard(files: List<File>): UpdateGuardRecord? = files.sortedBy { it.name }
        .mapNotNull { file ->
            val uuid = try { UUID.fromString(file.nameWithoutExtension) } catch (_: Exception) { null }
                ?: return@mapNotNull null
            UpdateGuardStore.read(context, uuid)?.takeIf { !it.ignored }
        }.maxByOrNull { it.time }
}
