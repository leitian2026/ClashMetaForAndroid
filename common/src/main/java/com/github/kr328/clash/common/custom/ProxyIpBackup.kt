package com.github.kr328.clash.common.custom

/**
 * CUSTOM #180: backup countries and per-country IP counts of the country IP page. Pure logic, no Android dependency.
 * A selected country whose pool is empty takes the IPs of the first usable backup country; nothing else changes.
 */
object ProxyIpBackup {
    /** At most this many backup countries are kept. */
    const val MAX = 2

    /** The pools after backups were applied, and which backup stands in for which selected country. */
    data class Fill(val ips: Map<String, List<String>>, val used: Map<String, String>)

    /** How many distinct IPs a country has; [partial] when some of its domain nodes have no known resolution (the real count may be higher); [unresolved] = how many of those domains. */
    data class IpCount(val count: Int, val partial: Boolean, val unresolved: Int = 0)

    /** Backups that can serve: not selected themselves, no blanks or repeats, in order, at most [MAX]. */
    fun usable(backups: List<String>, selected: Collection<String>): List<String> =
        backups.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().filter { it !in selected }.take(MAX)

    /** Selected countries that are really empty: no IPs and no unresolved domain (an incomplete pool is not a missing country). */
    fun empty(selected: Collection<String>, ips: Map<String, List<String>>, incomplete: Set<String>): List<String> =
        selected.distinct().filter { it !in incomplete && ips[it].isNullOrEmpty() }

    /** Gives each empty country the pool of the first backup that has IPs and is not taken yet; a backup serves one country. */
    fun fill(
        empty: List<String>,
        backups: List<String>,
        backupIps: Map<String, List<String>>,
        ips: Map<String, List<String>>,
    ): Fill {
        val result = LinkedHashMap(ips)
        val used = LinkedHashMap<String, String>()
        val taken = HashSet<String>()
        for (country in empty) {
            val backup = backups.firstOrNull { it !in taken && backupIps[it].orEmpty().isNotEmpty() } ?: continue
            taken += backup
            used[country] = backup
            result[country] = backupIps[backup].orEmpty()
        }
        return Fill(result, used)
    }

    /** Result note: \"US 暂无 IP，用备用 JP；…\". */
    fun note(used: Map<String, String>): String =
        used.entries.joinToString("；") { it.key + " 暂无 IP，用备用 " + it.value }

    /**
     * lastBackups after a run: the stand-ins found now, plus earlier ones for selected countries that still have no pool
     * (incomplete or empty: the planner keeps what was written for them, so the mark must stay with it).
     */
    fun next(
        previous: Map<String, String>, selected: Collection<String>, ips: Map<String, List<String>>,
        incomplete: Set<String>, used: Map<String, String>,
    ): Map<String, String> = previous.filterKeys { it in selected && (it in incomplete || ips[it].isNullOrEmpty()) } + used

    /** Home card line while a backup is in use: "备用中：US 美国 → JP 日本" ([label] names a code); empty when none is. */
    fun line(backups: Map<String, String>, label: (String) -> String = { it }): String =
        if (backups.isEmpty()) "" else "备用中：" + backups.entries.joinToString("；") { label(it.key) + " → " + label(it.value) }

    /**
     * IP counts per country from what is known: [servers] are the node servers per country, [resolved] the cached IPs per
     * domain (lower case, no trailing dot). A literal IP counts itself; a domain without a cached answer makes the country partial.
     */
    fun count(
        servers: Map<String, List<String>>,
        resolved: Map<String, List<String>>,
        isLiteral: (String) -> Boolean,
        isDomain: (String) -> Boolean,
    ): Map<String, IpCount> {
        val result = LinkedHashMap<String, IpCount>()
        servers.forEach { (country, list) ->
            val ips = LinkedHashSet<String>()
            val unresolved = LinkedHashSet<String>()
            list.forEach { server ->
                if (isLiteral(server)) ips += server
                else if (isDomain(server)) {
                    val key = server.lowercase().trimEnd('.')
                    val found = resolved[key]
                    if (found.isNullOrEmpty()) unresolved += key else ips.addAll(found)
                }
            }
            result[country] = IpCount(ips.size, unresolved.isNotEmpty(), unresolved.size)
        }
        return result
    }

    fun encodeCounts(counts: Map<String, IpCount>): String =
        counts.entries.joinToString("\n") { it.key + " " + it.value.count + " " + (if (it.value.partial) 1 else 0) + " " + it.value.unresolved }

    fun parseCounts(text: String): Map<String, IpCount> {
        val result = LinkedHashMap<String, IpCount>()
        text.lineSequence().forEach { line ->
            val parts = line.trim().split(' ')
            val count = parts.getOrNull(1)?.toIntOrNull() ?: return@forEach
            // an older answer has three fields; the fourth (unresolved domains) is then 0
            if ((parts.size == 3 || parts.size == 4) && parts[0].isNotEmpty()) {
                result[parts[0]] = IpCount(count, parts[2] == "1", parts.getOrNull(3)?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
            }
        }
        return result
    }

    /** \"12 个 IP\", \"12+ 个 IP\" (more may be unresolved), \"未解析，3 个域名\" (nothing known yet), \"未知\" (no figure). */
    fun countLabel(count: IpCount?): String = when {
        count == null -> "未知"
        count.count == 0 && count.partial -> if (count.unresolved > 0) "未解析，" + count.unresolved + " 个域名" else "未解析"
        count.partial -> count.count.toString() + "+ 个 IP"
        else -> count.count.toString() + " 个 IP"
    }

    /** Configured backups the source no longer has at all (a subscription update dropped the country); [available] = the countries of the source's nodes. */
    fun missing(backups: List<String>, available: Collection<String>): List<String> =
        backups.map { it.trim().uppercase() }.filter { it.isNotEmpty() && it !in available }

    /** True when some country still has domains without a cached answer (the picker then offers to resolve them). */
    fun hasUnresolved(counts: Map<String, IpCount>): Boolean = counts.values.any { it.unresolved > 0 }

    /** Result note for backups that could not stand in: "备用 JP 在订阅中已不存在；备用 SG 没有可用 IP"; empty when none is to report. */
    fun unusableNote(missing: List<String>, noIp: List<String>): String =
        (missing.map { "备用 $it 在订阅中已不存在" } + noIp.map { "备用 $it 没有可用 IP" }).joinToString("；")

    /**
     * Server mode: which written target node stands on a backup. [nodeCountry] = target node -> its country, [backups] = country ->
     * backup (see [next]), [written] = the nodes that have a written IP. A node without a written IP carries no mark.
     */
    fun nodeMarks(nodeCountry: Map<String, String>, backups: Map<String, String>, written: Set<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        nodeCountry.forEach { (node, country) ->
            val backup = backups[country]
            if (backup != null && node in written) result[node] = backup
        }
        return result
    }

    /** Home card line in server mode: "备用中：联通 US → JP 日本；…等 N 个" (the first [max] nodes); empty when none is. */
    fun nodeLine(marks: Map<String, String>, label: (String) -> String = { it }, max: Int = 3): String {
        if (marks.isEmpty()) return ""
        val shown = marks.entries.take(max).joinToString("；") { it.key + " → " + label(it.value) }
        return "备用中：" + shown + if (marks.size > max) "；等 " + marks.size + " 个" else ""
    }

    /** [label] with its count; the label alone when no counts are known at all. */
    fun withCount(label: String, code: String, counts: Map<String, IpCount>): String =
        if (counts.isEmpty()) label else label + "（" + countLabel(counts[code]) + "）"
}
