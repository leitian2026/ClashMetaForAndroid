package com.github.kr328.clash.design.custom.editor

// CUSTOM (changes.md #177): the problem list shows the lines of one half-done rename as a single entry. Android-free.
class ProblemEntry(val primary: Diagnostic, val members: List<Diagnostic>) {
    /** 0-based lines of every member, ascending. */
    val lines: List<Int> = members.map { it.line }.distinct().sorted()
    val isLinked: Boolean get() = primary.arg2.isNotEmpty()
}

object YamlProblemGroups {
    fun group(all: List<Diagnostic>): List<ProblemEntry> {
        val result = ArrayList<ProblemEntry>()
        val linked = LinkedHashMap<String, MutableList<Diagnostic>>()

        for (d in all) {
            if (d.arg2.isEmpty()) {
                result += ProblemEntry(d, listOf(d))
                continue
            }

            val key = if (d.kind == DiagKind.NameUnlinked) d.arg2 + "\u0000" + d.arg else d.arg + "\u0000" + d.arg2

            linked.getOrPut(key) { ArrayList() }.add(d)
        }

        for (members in linked.values) {
            result += ProblemEntry(members.firstOrNull { it.kind != DiagKind.NameUnlinked } ?: members[0], members)
        }

        return result.sortedBy { it.lines.first() }
    }

    fun count(all: List<Diagnostic>): Int = group(all).size
}
