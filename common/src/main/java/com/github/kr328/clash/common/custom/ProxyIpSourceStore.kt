package com.github.kr328.clash.common.custom

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Per-target-profile JSON persistence for country-based subscription IP rules. */
object ProxyIpSourceStore {
    private const val PREFIX = "custom_ip_source_"
    private const val SUFFIX = ".json"

    fun read(context: Context, targetUuid: UUID): ProxyIpSourceRule? =
        readFile(file(context, targetUuid))

    fun write(context: Context, rule: ProxyIpSourceRule): Boolean {
        return try {
            val target = file(context, UUID.fromString(rule.targetUuid))
            target.parentFile?.mkdirs()
            val temporary = target.resolveSibling(target.name + ".tmp")
            temporary.writeText(encode(rule.normalized()).toString(), Charsets.UTF_8)
            if (temporary.renameTo(target)) true else {
                temporary.delete()
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun delete(context: Context, targetUuid: UUID) {
        runCatching { file(context, targetUuid).delete() }
    }

    fun deleteBySource(context: Context, sourceUuid: UUID) {
        list(context).filter { it.sourceUuid == sourceUuid.toString() }.forEach { rule ->
            runCatching { file(context, UUID.fromString(rule.targetUuid)).delete() }
        }
    }

    fun list(context: Context): List<ProxyIpSourceRule> {
        return context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty().mapNotNull(::readFile)
    }

    /** Latest saved target rule per subscription; older target rules remain stored but are inactive for automatic runs. */
    fun latestBySource(context: Context): Map<String, ProxyIpSourceRule> {
        val saved = context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty().mapNotNull { file ->
            readFile(file)?.let { ProxyIpSourceRuleSelection.SavedRule(it, file.lastModified()) }
        }
        return ProxyIpSourceRuleSelection.latestBySource(saved)
    }

    fun latestForSource(context: Context, sourceUuid: UUID): ProxyIpSourceRule? =
        latestBySource(context)[sourceUuid.toString()]

    /** Cheap check on file names only (nothing is parsed): is there any saved rule at all? */
    fun hasAnyRule(context: Context): Boolean =
        context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty().isNotEmpty()

    /** Target profile ids that have a saved rule. File names only (no file is opened or parsed). */
    fun ruleTargetIds(context: Context): Set<String> =
        context.filesDir.listFiles { item -> item.isFile }.orEmpty()
            .mapNotNull { ProxyIpSourceTargetFollow.ruleTargetIdOf(it.name, PREFIX, SUFFIX) }.toSet()

    /** Cheap change marker of all rule files (name, modified time, length); empty when there is no rule. Nothing is parsed. */
    fun ruleStamp(context: Context): String =
        context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty().sortedBy { it.name }
            .joinToString("|") { it.name + ":" + it.lastModified() + ":" + it.length() }

    /**
     * Returns the valid saved rule whose backing file was modified most recently. Only the newest
     * files are parsed (newest first), normally exactly one.
     */
    fun mostRecentlySaved(context: Context): ProxyIpSourceRule? =
        context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .firstNotNullOfOrNull(::readFile)

    /**
     * CUSTOM #180: the valid saved rule the home card shows ([ProxyIpResultText.homeRule]: one whose last run failed, otherwise the
     * one written most recently). Parses every rule file, which is a handful of small files; callers cache it under [ruleStamp].
     */
    fun forHome(context: Context): ProxyIpSourceRule? =
        ProxyIpResultText.homeRule(
            context.filesDir.listFiles { item ->
                item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
            }.orEmpty().sortedBy { it.name }.mapNotNull(::readFile),
        )

    /** For handing one rule to the :background process inside a Bundle. */
    fun toJson(rule: ProxyIpSourceRule): String = encode(rule.normalized()).toString()

    fun fromJson(text: String): ProxyIpSourceRule? = try {
        decode(JSONObject(text))
    } catch (_: Exception) {
        null
    }

    /**
     * Rewrites both profile UUIDs after backup restoration. Rules with a missing source or target
     * are discarded rather than left pointing at unrelated profiles.
     */
    fun remapRestored(context: Context, uuidMap: Map<String, UUID>): List<String> {
        val failed = ArrayList<String>()
        val files = context.filesDir.listFiles { item ->
            item.isFile && item.name.startsWith(PREFIX) && item.name.endsWith(SUFFIX)
        }.orEmpty()
        files.forEach { sourceFile ->
            val oldTargetUuid = sourceFile.name.removePrefix(PREFIX).removeSuffix(SUFFIX)
            if (oldTargetUuid !in uuidMap) return@forEach
            val rule = readFile(sourceFile)
            if (rule == null) {
                sourceFile.delete()
                failed += sourceFile.name
                return@forEach
            }
            val source = uuidMap[rule.sourceUuid]
            val target = uuidMap[rule.targetUuid]
            if (source == null || target == null) {
                sourceFile.delete()
                failed += sourceFile.name
                return@forEach
            }
            val remapped = rule.copy(sourceUuid = source.toString(), targetUuid = target.toString())
            if (!write(context, remapped)) {
                failed += sourceFile.name
            } else if (sourceFile.name != file(context, target).name) {
                sourceFile.delete()
            }
        }
        return failed
    }

    private fun file(context: Context, uuid: UUID): File =
        context.filesDir.resolve(PREFIX + uuid + SUFFIX)

    private fun readFile(file: File): ProxyIpSourceRule? {
        return try {
            if (!file.isFile || file.length() <= 0L) null
            else decode(JSONObject(file.readText(Charsets.UTF_8)))
        } catch (_: Exception) {
            null
        }
    }

    private fun encode(rule: ProxyIpSourceRule): JSONObject = JSONObject().apply {
        put("sourceUuid", rule.sourceUuid)
        put("targetUuid", rule.targetUuid)
        put("mode", rule.mode.name)
        put("selectedCountries", JSONArray(rule.selectedCountries))
        put("nodeCountries", JSONObject().apply {
            rule.nodeCountries.forEach { (node, countries) -> put(node, JSONArray(countries.sorted())) }
        })
        put("countPerCountry", rule.countPerCountry)
        put("hostsDomain", rule.hostsDomain)
        put("hostsAutoTarget", rule.hostsAutoTarget)
        put("hostsOriginalEntry", rule.hostsOriginalEntry)
        put("applyPort", rule.applyPort)
        put("serverNodeNames", JSONArray(rule.serverNodeNames))
        put("serverNodeCountries", JSONObject(rule.serverNodeCountries))
        put("lastWrittenIps", JSONObject().apply {
            rule.lastWrittenIps.forEach { (key, values) -> put(key, JSONArray(values)) }
        })
        put("originalServers", JSONObject(rule.originalServers))
        put("lastNodeCountries", JSONObject(rule.lastNodeCountries))
        put("pendingRerun", rule.pendingRerun)
        put("lastAppliedAt", rule.lastAppliedAt)
        put("lastResult", rule.lastResult)
        put("followGroup", rule.followGroup)
        put("history", encodeHistory(rule.history))
        put("reachCheck", rule.reachCheck)
        put("pendingPort", rule.pendingPort)
        put("pendingPortSince", rule.pendingPortSince)
        put("backupCountries", JSONArray(rule.backupCountries))
        put("lastBackups", JSONObject(rule.lastBackups))
        put("lastBackupNodes", JSONObject(rule.lastBackupNodes))
        put("targetSelectedAt", rule.targetSelectedAt)
    }

    private fun encodeHistory(history: List<ProxyIpHistoryEntry>): JSONArray = JSONArray().apply {
        history.forEach { item ->
            put(JSONObject().apply {
                put("at", item.at)
                put("trigger", item.trigger)
                put("node", item.node)
                put("lines", JSONArray(item.lines))
                if (item.changes.isNotEmpty()) put("changes", JSONArray().apply { // CUSTOM #180: the real IP lists, for the +/− view
                    item.changes.forEach { change ->
                        put(JSONObject().apply {
                            put("k", change.key)
                            put("b", JSONArray(change.before))
                            put("a", JSONArray(change.after))
                        })
                    }
                })
                if (item.notes.isNotEmpty()) put("notes", JSONArray(item.notes))
            })
        }
    }

    // an older rule file has no "history"; an item that cannot be read is skipped, the others stay
    private fun decodeHistory(array: JSONArray?): List<ProxyIpHistoryEntry> {
        if (array == null) return emptyList()
        val result = ArrayList<ProxyIpHistoryEntry>()
        for (index in 0 until minOf(array.length(), ProxyIpHistory.MAX_ENTRIES)) {
            val item = array.optJSONObject(index) ?: continue
            val lines = historyStrings(item.optJSONArray("lines"))
            // an older record has no "changes" / "notes"; the history page then reads "lines"
            val changes = item.optJSONArray("changes").let { list ->
                if (list == null) emptyList() else (0 until minOf(list.length(), ProxyIpHistory.MAX_CHANGES)).mapNotNull { position ->
                    list.optJSONObject(position)?.let { change ->
                        ProxyIpChange(change.optString("k"), historyStrings(change.optJSONArray("b")), historyStrings(change.optJSONArray("a")))
                    }
                }
            }
            val at = item.optLong("at")
            if (at > 0L) {
                result += ProxyIpHistoryEntry(
                    at, item.optString("trigger"), item.optString("node"), lines, changes, historyStrings(item.optJSONArray("notes")),
                )
            }
        }
        return result
    }

    private fun historyStrings(list: JSONArray?): List<String> =
        if (list == null) emptyList() else (0 until list.length()).map { list.optString(it) }.filter { it.isNotBlank() }

    private fun decode(json: JSONObject): ProxyIpSourceRule {
        val ips = LinkedHashMap<String, List<String>>()
        val ipObject = json.optJSONObject("lastWrittenIps") ?: JSONObject()
        val ipKeys = ipObject.keys()
        while (ipKeys.hasNext()) {
            val key = ipKeys.next()
            val values = ipObject.optJSONArray(key) ?: JSONArray()
            ips[key] = (0 until values.length()).map { values.optString(it) }.filter { it.isNotBlank() }
        }
        return ProxyIpSourceRule(
            sourceUuid = UUID.fromString(json.getString("sourceUuid")).toString(),
            targetUuid = UUID.fromString(json.getString("targetUuid")).toString(),
            mode = ProxyIpSourceRule.Mode.valueOf(json.getString("mode")),
            nodeCountries = countrySets(json.optJSONObject("nodeCountries")),
            selectedCountries = json.optJSONArray("selectedCountries").let { array ->
                if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }
            },
            countPerCountry = json.optInt("countPerCountry", 1).coerceAtLeast(1),
            hostsDomain = json.optString("hostsDomain"),
            hostsAutoTarget = json.optBoolean("hostsAutoTarget", false),
            hostsOriginalEntry = json.optString("hostsOriginalEntry"),
            applyPort = json.optBoolean("applyPort", false),
            serverNodeNames = json.optJSONArray("serverNodeNames").let { array ->
                if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }
            },
            lastWrittenIps = ips,
            serverNodeCountries = stringMap(json.optJSONObject("serverNodeCountries")),
            originalServers = stringMap(json.optJSONObject("originalServers")),
            lastNodeCountries = stringMap(json.optJSONObject("lastNodeCountries")),
            pendingRerun = json.optString("pendingRerun"),
            lastAppliedAt = json.optLong("lastAppliedAt"),
            lastResult = json.optString("lastResult"),
            followGroup = json.optString("followGroup"),
            history = decodeHistory(json.optJSONArray("history")),
            reachCheck = json.optBoolean("reachCheck", false),
            pendingPort = json.optString("pendingPort"),
            pendingPortSince = json.optLong("pendingPortSince"),
            backupCountries = historyStrings(json.optJSONArray("backupCountries")).take(ProxyIpBackup.MAX),
            lastBackups = stringMap(json.optJSONObject("lastBackups")),
            lastBackupNodes = stringMap(json.optJSONObject("lastBackupNodes")),
            targetSelectedAt = json.optLong("targetSelectedAt", 0L),
        )
    }

    private fun countrySets(json: JSONObject?): Map<String, Set<String>> {
        if (json == null) return emptyMap()
        val result = LinkedHashMap<String, Set<String>>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val values = json.optJSONArray(key) ?: JSONArray()
            result[key] = (0 until values.length()).map { values.optString(it) }.filter { it.isNotBlank() }.toSet()
        }
        return result
    }

    private fun stringMap(json: JSONObject?): Map<String, String> {
        if (json == null) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = json.optString(key)
        }
        return result
    }
}
