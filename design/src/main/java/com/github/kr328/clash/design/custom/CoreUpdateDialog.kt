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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// CUSTOM #187: asks mihomo's repository for newer core commits; only on a tap, nothing is cached
object CoreUpdateDialog {
    private const val COMMITS = "https://api.github.com/repos/MetaCubeX/mihomo/commits"
    private const val BRANCH = "Alpha" // the branch of the core submodule
    private const val LATEST = 100
    private const val RECENT = 10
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

    private fun report(context: Context): String {
        val current = CoreUpdateRules.hashOf(Bridge.nativeCoreVersion())
            ?: return context.getString(R.string.core_update_no_version)

        val latest = fetch(context, BRANCH, LATEST)
        val recent = fetch(context, current, RECENT)
        val newer = CoreUpdateRules.newer(latest, current)

        // Chinese system: translate the titles about to be shown; a failure leaves the original text
        val language = CoreUpdateTranslator.targetLanguage()
        var failed = false

        if (language != null) {
            try {
                val titles = ((newer ?: latest) + recent).map { CoreUpdateRules.title(it) }

                CoreUpdateTranslator.translate(titles, language)
            } catch (e: Exception) {
                failed = true
            }
        }

        fun lines(commits: List<CoreCommit>) = CoreUpdateRules.lines(commits) { title ->
            language?.let { CoreUpdateTranslator.cached(title, it) }
        }

        val status = when {
            newer == null -> context.getString(R.string.core_update_not_found, LATEST) +
                "\n\n" + lines(latest)
            newer.isEmpty() -> context.getString(R.string.core_update_latest)
            else -> context.getString(R.string.core_update_newer, newer.size) +
                "\n\n" + lines(newer)
        }

        return listOfNotNull(
            if (failed) context.getString(R.string.core_update_translate_failed) else null,
            context.getString(R.string.core_update_current, current),
            status,
            context.getString(R.string.core_update_recent, recent.size) +
                "\n\n" + lines(recent),
        ).joinToString("\n\n———\n\n")
    }

    private fun fetch(context: Context, from: String, count: Int): List<CoreCommit> {
        val connection = URL("$COMMITS?sha=$from&per_page=$count").openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "ClashMetaForAndroid-custom")

            val code = connection.responseCode

            if (code == 403 || code == 429) throw IOException(context.getString(R.string.core_update_limited))
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")

            val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })

            return (0 until array.length()).map {
                val item = array.getJSONObject(it)
                val commit = item.getJSONObject("commit")

                CoreCommit(
                    item.getString("sha"),
                    commit.getJSONObject("committer").getString("date"),
                    commit.getString("message"),
                )
            }
        } finally {
            connection.disconnect()
        }
    }
}
