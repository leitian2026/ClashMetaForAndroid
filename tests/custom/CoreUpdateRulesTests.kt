package com.github.kr328.clash.design.custom.editor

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
        check(CoreUpdateRules.lines(list.take(2)) == "2027-01-02  three\n\n2027-01-01  two", "core: lines")
        check(
            CoreUpdateRules.lines(list.take(2)) { if (it == "two") "二" else null } ==
                "2027-01-02  three\n\n2027-01-01  二",
            "core: translated lines",
        )
    }
}
