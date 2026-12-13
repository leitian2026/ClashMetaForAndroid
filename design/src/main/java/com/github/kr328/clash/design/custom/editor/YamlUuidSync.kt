package com.github.kr328.clash.design.custom.editor

// CUSTOM (changes.md #182): after a uuid was typed, the two values derived from it are filled in too,
// when their lines exist in the same node block: x-padding-header = characters 2-7 of the first segment, x-padding-key =
// "_" + characters 2-7 of the last segment. Only existing lines are changed (never added); quotes and trailing comments
// are kept. Android-free.
object YamlUuidSync {
    class Plan(val changes: List<YamlRename.Change>, val names: List<String>)

    private val uuidLine = Regex("""^(\s*(?:-\s+)?)uuid\s*:\s*("([^"]*)"|'([^']*)'|[^\s#]+)""")
    private val uuidValue = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private const val HEADER = "x-padding-header"
    private const val KEY = "x-padding-key"

    fun isUuidLine(text: String): Boolean = uuidLine.containsMatchIn(text)

    /** The changes for the node block that holds the 0-based [line] of [text], or null when there is nothing to change. */
    fun plan(text: String, line: Int): Plan? {
        val lines = YamlFix.splitLines(text)
        val head = lines.getOrNull(line) ?: return null
        val match = uuidLine.find(head.text) ?: return null
        val raw = match.groupValues[3].ifEmpty { match.groupValues[4] }.ifEmpty { match.groupValues[2] }

        if (!uuidValue.matches(raw)) return null

        val parts = raw.split('-')
        val values = mapOf(HEADER to parts[0].substring(1, 7), KEY to "_" + parts[4].substring(1, 7))
        val column = match.groupValues[1].length
        var from = line
        var to = line

        // a uuid on a list item's "- " line owns only the lines after it; otherwise the block grows to both sides
        if (!match.groupValues[1].contains('-')) {
            while (from > 0 && inBlock(lines[from - 1].text, column)) from--
        }

        while (to + 1 < lines.size && inBlock(lines[to + 1].text, column)) to++

        for (i in from..to) if (i != line && uuidLine.containsMatchIn(lines[i].text)) return null // two nodes: do not guess

        val changes = ArrayList<YamlRename.Change>()
        val names = ArrayList<String>()

        for ((name, value) in values) {
            val own = (from..to).filter { keyLine(name).containsMatchIn(lines[it].text) }

            if (own.size != 1) continue

            val source = lines[own[0]]
            val replaced = rewrite(source.text, name, value)

            if (replaced == source.text) continue

            changes += YamlRename.Change(source.start, source.start + source.text.length, replaced)
            names += name
        }

        return if (changes.isEmpty()) null else Plan(changes.sortedBy { it.start }, names.sorted())
    }

    private fun keyLine(name: String) = Regex("""^\s*(?:-\s+)?""" + Regex.escape(name) + """\s*:""")

    private fun inBlock(text: String, column: Int): Boolean {
        if (text.isBlank() || text.trimStart().startsWith("#")) return true

        return text.takeWhile { it == ' ' }.length >= column
    }

    private fun rewrite(text: String, name: String, value: String): String {
        val m = Regex("""^(\s*(?:-\s+)?""" + Regex.escape(name) + """\s*:)(\s*)("[^"]*"|'[^']*'|[^\s#]*)(.*)$""").find(text) ?: return text
        val old = m.groupValues[3]
        val quote = old.firstOrNull()?.takeIf { (it == '"' || it == '\'') && old.length >= 2 }
        val shown = if (quote == null) value else quote + value + quote
        val gap = m.groupValues[2].ifEmpty { " " }
        val rest = m.groupValues[4]
        val glue = if (old.isEmpty() && rest.startsWith("#")) " " else ""

        return m.groupValues[1] + gap + shown + glue + rest
    }
}
