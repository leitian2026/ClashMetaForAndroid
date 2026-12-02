package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.common.custom.CarrierSwitchEnabledStore
import com.github.kr328.clash.common.custom.FileStamp
import com.github.kr328.clash.common.custom.IssuesInputKey
import com.github.kr328.clash.common.custom.NetworkIdentitySnapshot
import com.github.kr328.clash.common.custom.NetworkIdentityStore
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.RenderGate
import com.github.kr328.clash.common.custom.StampedValue
import com.github.kr328.clash.common.custom.UpdateGuardRecord
import com.github.kr328.clash.common.custom.UpdateGuardStore
import com.github.kr328.clash.core.custom.IssuesSnapshot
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
    private val proxyIpStatus = StampedValue<String?>()
    private val switchEnabled = StampedValue<Boolean>()
    private val updateGuard = StampedValue<UpdateGuardRecord?>()
    private val gate = RenderGate<IssuesInputKey>()
    private var lastState: IssuesDisplayState.Summary? = null

    private class Built(val key: IssuesInputKey, val summary: IssuesDisplayState.Summary?)

    /** [raw] is the core's issues text (null when stopped or when asking the core failed with [readFailed]). */
    suspend fun refresh(running: Boolean, raw: String?, readFailed: String?): IssuesDisplayState.Summary {
        val built = withContext(Dispatchers.IO) { build(running, raw, readFailed) }
        val summary = built.summary ?: return checkNotNull(lastState)
        withContext(Dispatchers.Main) { cards.setIssues(summary) }
        lastState = summary
        gate.rendered(built.key)
        return summary
    }

    // Runs on the IO dispatcher. Returns summary == null when nothing changed since the last drawing.
    private fun build(running: Boolean, raw: String?, readFailed: String?): Built {
        val identityStamp = NetworkIdentityStore.stamp(context)
        val ruleStamp = ProxyIpSourceStore.ruleStamp(context)
        val switchStamp = CarrierSwitchEnabledStore.stamp(context)
        val guardFiles = updateGuardFiles()
        val guardStamp = FileStamp.ofAll(guardFiles)
        val key = IssuesInputKey(running, raw, readFailed, identityStamp, ruleStamp, switchStamp, guardStamp)
        if (lastState != null && !gate.needsRender(key)) return Built(key, null)

        var snapshot: IssuesSnapshot? = null
        var failed = readFailed
        if (raw != null && failed == null) {
            try {
                snapshot = IssuesSnapshot.parse(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            }
        }
        val summary = IssuesDisplayState.Summary(
            running = running,
            snapshot = snapshot,
            identity = identity.get(identityStamp) { NetworkIdentityStore.read(context) },
            proxyIpStatus = proxyIpStatus.get(ruleStamp) {
                ProxyIpSourceStore.mostRecentlySaved(context)
                    ?.takeIf { it.lastAppliedAt > 0L && it.lastResult.isNotBlank() }
                    ?.let { ProxyIpResultText.withTime(it.lastResult, it.lastAppliedAt, System.currentTimeMillis()) } // CUSTOM #180: plus the time of the last write
            },
            automaticEnabled = switchEnabled.get(switchStamp) { CarrierSwitchEnabledStore.read(context) },
            updateGuard = updateGuard.get(guardStamp) { readUpdateGuard(guardFiles) },
            readFailed = failed,
        )
        return Built(key, summary)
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
