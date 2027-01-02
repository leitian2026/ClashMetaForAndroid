package com.github.kr328.clash.design.custom

// CUSTOM #187: the pure part of the core update check
data class CoreCommit(val sha: String, val date: String, val message: String)

object CoreUpdateRules {
    // the core version reads like "Alpha_1014944_270101"
    fun hashOf(version: String): String? {
        return Regex("[_-]([0-9a-f]{7})[_-]").findAll(version).lastOrNull()?.groupValues?.get(1)
    }

    // latest is newest first; null when the current commit is not among them
    fun newer(latest: List<CoreCommit>, current: String): List<CoreCommit>? {
        val index = latest.indexOfFirst { it.sha.startsWith(current) }

        return if (index < 0) null else latest.take(index)
    }

    // one line per commit: date and the first line of the message
    fun lines(commits: List<CoreCommit>): String {
        return commits.joinToString("\n\n") {
            "${it.date.take(10)}  ${it.message.lineSequence().first().trim()}"
        }
    }
}
