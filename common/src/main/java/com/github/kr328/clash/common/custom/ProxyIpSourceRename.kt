package com.github.kr328.clash.common.custom

/** CUSTOM #180: applies editor node renames to persisted country-IP rule references. */
object ProxyIpSourceRename {
    fun apply(
        rule: ProxyIpSourceRule,
        renames: List<Pair<String, String>>,
        definedNames: Set<String>,
    ): ProxyIpSourceRule? {
        val merged = CarrierSwitchRename.merge(renames)
        if (merged.isEmpty()) return null
        val directTargets = renames.toMap()

        fun renamed(name: String): String? {
            val target = merged[name] ?: return null
            return target.takeIf { name !in definedNames && it in definedNames }
        }

        fun <T> renameKeys(values: Map<String, T>): Map<String, T> {
            if (values.isEmpty()) return values
            val result = LinkedHashMap<String, T>()
            values.forEach { (name, value) ->
                if (renamed(name) == null) result[name] = value
            }
            val renamedEntries = values.entries
                .mapNotNull { entry -> renamed(entry.key)?.let { it to entry } }
                .groupBy({ it.first }, { it.second })
            renamedEntries.forEach { (target, entries) ->
                val winner = entries.firstOrNull { directTargets[it.key] == target } ?: entries.first()
                if (!result.containsKey(target)) result[target] = winner.value
            }
            return result
        }

        val result = rule.copy(
            nodeCountries = renameKeys(rule.nodeCountries),
            serverNodeNames = rule.serverNodeNames.map { renamed(it) ?: it }.distinct(),
            serverNodeCountries = renameKeys(rule.serverNodeCountries),
            originalServers = renameKeys(rule.originalServers),
            lastWrittenIps = if (rule.mode == ProxyIpSourceRule.Mode.Server) {
                renameKeys(rule.lastWrittenIps)
            } else rule.lastWrittenIps,
            lastBackupNodes = if (rule.mode == ProxyIpSourceRule.Mode.Server) renameKeys(rule.lastBackupNodes) else rule.lastBackupNodes, // CUSTOM #180
            hostsDomain = if (rule.mode == ProxyIpSourceRule.Mode.Hosts && rule.hostsAutoTarget) {
                renamed(rule.hostsDomain) ?: rule.hostsDomain
            } else rule.hostsDomain,
        )
        return result.takeIf { it != rule }
    }
}
