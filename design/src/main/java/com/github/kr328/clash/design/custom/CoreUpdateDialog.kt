package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.core.bridge.Bridge
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// CUSTOM #187: asks mihomo's repository for newer core commits; only on a tap, nothing is cached
object CoreUpdateDialog {
    private const val REPO = "https://api.github.com/repos/MetaCubeX/mihomo"
    private const val BRANCH = "Alpha" // the branch of the core submodule
    private const val LATEST = 100
    private const val TIMEOUT = 10_000

    fun show(context: Context) {
        val scope = MainScope()
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.core_update_title)
            .setMessage(R.string.core_update_checking)
            .setPositiveButton(R.string.core_update_close, null)
            .setOnDismissListener { scope.cancel() }
            .show()

        scope.launch {
            val text = try {
                withContext(Dispatchers.IO) { report(context) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e

                context.getString(R.string.core_update_failed, e.message ?: e.javaClass.simpleName)
            }

            dialog.setMessage(text)
        }
    }

    // the three versions first, then only what was fixed or added since the current one
    private fun report(context: Context): String {
        val current = CoreUpdateRules.hashOf(Bridge.nativeCoreVersion())
            ?: return context.getString(R.string.core_update_no_version)

        val latest = fetch(context, BRANCH, LATEST)
        val own = fetch(context, current, 1).first()
        val newer = CoreUpdateRules.newer(latest, current)

        val dev = "alpha-" + latest.first().sha.take(7)
        val devLine = if (newer?.isEmpty() == true) R.string.core_update_dev_same else R.string.core_update_dev_newer
        val header = listOf(
            context.getString(R.string.core_update_current, "alpha-$current", CoreUpdateRules.day(own)),
            context.getString(devLine, dev),
            stable(context, current),
        ).joinToString("\n")

        if (newer?.isEmpty() == true) return header

        return header + "\n\n" + changes(context, newer ?: latest, newer == null)
    }

    private fun stable(context: Context, current: String): String {
        return try {
            val tag = JSONObject(get(context, "$REPO/releases/latest")).getString("tag_name")
            // seen from the current commit, a release it already contains is "behind"
            val status = JSONObject(get(context, "$REPO/compare/$current...$tag?per_page=1")).getString("status")
            val included = status == "behind" || status == "identical"

            context.getString(
                if (included) R.string.core_update_stable_included else R.string.core_update_stable_newer,
                tag,
            )
        } catch (e: Exception) {
            context.getString(R.string.core_update_stable_failed, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun changes(context: Context, commits: List<CoreCommit>, partial: Boolean): String {
        val changes = commits.mapNotNull { CoreUpdateRules.change(it) }

        // Chinese system: translate what is about to be shown; a failure leaves the original text
        val language = CoreUpdateTranslator.targetLanguage()
        var failed = false

        if (language != null) {
            try {
                CoreUpdateTranslator.translate(changes.map { it.text }, language)
            } catch (e: Exception) {
                failed = true
            }
        }

        fun section(title: Int, fix: Boolean): String? {
            val lines = changes.filter { it.fix == fix }.map { change ->
                "· " + (language?.let { CoreUpdateTranslator.cached(change.text, it) } ?: change.text)
            }

            return if (lines.isEmpty()) null else context.getString(title) + "\n" + lines.joinToString("\n")
        }

        val others = commits.size - changes.size

        return listOfNotNull(
            if (partial) context.getString(R.string.core_update_partial, commits.size) else null,
            if (failed) context.getString(R.string.core_update_translate_failed) else null,
            section(R.string.core_update_fixes, true),
            section(R.string.core_update_features, false),
            if (others > 0) context.getString(R.string.core_update_others, others) else null,
        ).joinToString("\n\n")
    }

    private fun fetch(context: Context, from: String, count: Int): List<CoreCommit> {
        val array = JSONArray(get(context, "$REPO/commits?sha=$from&per_page=$count"))

        return (0 until array.length()).map {
            val item = array.getJSONObject(it)
            val commit = item.getJSONObject("commit")

            CoreCommit(
                item.getString("sha"),
                commit.getJSONObject("committer").getString("date"),
                commit.getString("message"),
            )
        }
    }

    private fun get(context: Context, address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "ClashMetaForAndroid-custom")

            val code = connection.responseCode

            if (code == 403 || code == 429) throw IOException(context.getString(R.string.core_update_limited))
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")

            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
