package com.github.kr328.clash.design.custom

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// CUSTOM #187: commit titles in Chinese through the endpoint behind Edge's page translation (no key).
// A title always translates the same way, so results are kept while the process lives.
object CoreUpdateTranslator {
    private const val ENDPOINT = "https://edge.microsoft.com/translate/translatetext"
    private const val BATCH = 50
    private const val TIMEOUT = 10_000

    private val known = ConcurrentHashMap<String, String>() // "language|title" -> translation

    // null: the system language is not Chinese
    fun targetLanguage(): String? {
        val locale = Locale.getDefault()
        if (locale.language != "zh") return null

        val traditional = locale.script == "Hant" ||
            (locale.script.isEmpty() && locale.country in listOf("TW", "HK", "MO"))

        return if (traditional) "zh-Hant" else "zh-Hans"
    }

    fun cached(title: String, language: String): String? = known["$language|$title"]

    // throws when a request fails; batches done before it stay
    fun translate(titles: List<String>, language: String) {
        titles.distinct().filter { cached(it, language) == null }.chunked(BATCH).forEach { batch ->
            request(batch, language).forEachIndexed { index, text ->
                known["$language|${batch[index]}"] = text
            }
        }
    }

    private fun request(titles: List<String>, language: String): List<String> {
        val url = URL("$ENDPOINT?from=&to=$language&isEnterpriseClient=false")
        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ClashMetaForAndroid-custom")
            connection.outputStream.use { it.write(JSONArray(titles).toString().toByteArray()) }

            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")

            val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            if (array.length() != titles.size) throw IOException("unexpected response")

            return titles.indices.map {
                array.getJSONObject(it).getJSONArray("translations").getJSONObject(0).getString("text")
            }
        } finally {
            connection.disconnect()
        }
    }
}
