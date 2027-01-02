package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.design.custom.CoreChange
import com.github.kr328.clash.design.custom.CoreCommit
import com.github.kr328.clash.design.custom.CoreUpdateRules

object CoreUpdateRulesTests {
    fun run() {
        check(CoreUpdateRules.hashOf("Alpha_1014944_270101") == "1014944", "core: hash from version")
        check(CoreUpdateRules.hashOf("Alpha-1014944-270101") == "1014944", "core: hash from shown version")
        check(CoreUpdateRules.hashOf("unknown") == null, "core: no hash")

        val list = listOf(
            CoreCommit("ccc3333000", "2027-01-02T01:00:00Z", "three\n\nbody"),
            CoreCommit("bbb2222000", "2027-01-01T01:00:00Z", "two"),
            CoreCommit("aaa1111000", "2026-12-31T01:00:00Z", "one"),
        )

        check(CoreUpdateRules.newer(list, "aaa1111")?.size == 2, "core: two newer")
        check(CoreUpdateRules.newer(list, "ccc3333")?.isEmpty() == true, "core: up to date")
        check(CoreUpdateRules.newer(list, "ddd4444") == null, "core: current missing")
        fun change(message: String) = CoreUpdateRules.change(CoreCommit("a", "2026-12-26T08:00:00Z", message))

        check(change("fix: a race (#3738)\n\nbody") == CoreChange(true, "a race"), "core: fix")
        check(change("feat(dns): add DoQ") == CoreChange(false, "add DoQ"), "core: feature with scope")
        check(change("Fix panic in tuic") == CoreChange(true, "panic in tuic"), "core: fix without colon")
        check(change("chore: rewrite tests") == null, "core: internal change")
        check(change("fixture update") == null, "core: not a fix")
        check(CoreUpdateRules.day(list.first()) == "01-02", "core: day")
    }
}
