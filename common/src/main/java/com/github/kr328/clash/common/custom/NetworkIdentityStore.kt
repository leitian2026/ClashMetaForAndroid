package com.github.kr328.clash.common.custom

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** CUSTOM (CUSTOM.md #168): no polling and no multi-process SharedPreferences. */
object NetworkIdentityStore {
    private const val FILE_NAME = "custom_network_identity.json"
    private val lock = Any()
    private fun file(context: Context) = AtomicFile(File(context.applicationContext.filesDir, FILE_NAME))

    fun read(context: Context): NetworkIdentitySnapshot? = synchronized(lock) {
        readUnlocked(context)
    }

    /** CUSTOM (changes.md #35): cheap change marker of the file (nothing is opened); take it BEFORE [read]. */
    fun stamp(context: Context): String =
        FileStamp.of(File(context.applicationContext.filesDir, FILE_NAME))

    fun write(context: Context, value: NetworkIdentitySnapshot) = synchronized(lock) {
        writeUnlocked(context, value)
    }

    /** Write a switch result only while the stored identity still belongs to the same network. */
    fun writeIfSignature(
        context: Context,
        expectedSignature: String,
        value: NetworkIdentitySnapshot,
    ): Boolean = synchronized(lock) {
        val current = readUnlocked(context) ?: return@synchronized false
        if (current.signature != expectedSignature || value.signature != expectedSignature) {
            return@synchronized false
        }
        writeUnlocked(context, value)
        true
    }

    private fun readUnlocked(context: Context): NetworkIdentitySnapshot? {
        return try {
            val json = JSONObject(String(file(context).readFully(), Charsets.UTF_8))
            NetworkIdentitySnapshot(
                signature = json.optString("signature"),
                operator = json.optString("operator"),
                province = json.optString("province"),
                city = json.optString("city"),
                error = json.optString("error"),
                source = json.optString("source"),
                checkedAt = json.optLong("checkedAt"),
                rawOperator = json.optString("rawOperator", ""),
                diagnostic = json.optString("diagnostic", ""),
                switchResult = json.optString("switchResult", ""),
                switchError = json.optString("switchError", ""),
                switchNotice = json.optString("switchNotice", ""),
                switchMissing = json.optString("switchMissing", ""),
                switchAt = json.optLong("switchAt"),
            )
        } catch (_: Exception) { null }
    }

    private fun writeUnlocked(context: Context, value: NetworkIdentitySnapshot) {
        val previous = if (value.hasSwitchText) readUnlocked(context) else null
        val switchAt = value.stampSwitch(previous, System.currentTimeMillis()).switchAt
        val atomic = file(context)
        var stream: java.io.FileOutputStream? = null
        try {
            val output = atomic.startWrite()
            stream = output
            val json = JSONObject()
                .put("signature", value.signature)
                .put("operator", value.operator)
                .put("province", value.province)
                .put("city", value.city)
                .put("error", value.error)
                .put("source", value.source)
                .put("checkedAt", value.checkedAt)
                .put("rawOperator", value.rawOperator)
                .put("diagnostic", value.diagnostic)
                .put("switchResult", value.switchResult)
                .put("switchError", value.switchError)
                .put("switchNotice", value.switchNotice)
                .put("switchMissing", value.switchMissing)
                .put("switchAt", switchAt)
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
            stream = null
        } catch (_: Exception) {
            if (stream != null) atomic.failWrite(stream)
        }
    }
}
