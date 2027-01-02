package com.github.kr328.clash.design.custom

// CUSTOM #187: the pure part of the core update check
data class CoreCommit(val sha: String, val date: String, val message: String)

data class CoreChange(val fix: Boolean, val text: String)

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

    // what a "fix" or "feat" commit changed, without that prefix and the trailing issue number;
    // null for every other commit (tests, refactoring and the like)
    fun change(commit: CoreCommit): CoreChange? {
        val title = commit.message.lineSequence().first().trim()
        val prefix = PREFIX.find(title) ?: return null
        val text = title.substring(prefix.value.length).replace(ISSUE, "").trim()

        return if (text.isEmpty()) null else CoreChange(prefix.groupValues[1].lowercase() == "fix", text)
    }

    // "2026-12-26T08:00:00Z" -> "12-26"
    fun day(commit: CoreCommit): String = commit.date.drop(5).take(5)

    private val PREFIX = Regex("^(fix|feat)(\\([^)]*\\))?!?(\\s*[:：]\\s*|\\s+)", RegexOption.IGNORE_CASE)
    private val ISSUE = Regex("\\s*[(（]#\\d+[)）]\\s*$")
}
