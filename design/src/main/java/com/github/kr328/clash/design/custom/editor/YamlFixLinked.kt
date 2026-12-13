package com.github.kr328.clash.design.custom.editor

// CUSTOM (changes.md #177): repairs for a rename that was done halfway (see YamlLintLink). Both ends of the pair offer the
// same two choices: rename the definition to the name the references use, or change every reference back to the defined
// name. Nothing is preselected, because only the user knows which name is the wanted one.
internal object YamlFixLinked {
    private class Ends(val missing: String, val defined: String)

    private fun ends(d: Diagnostic): Ends? {
        if (d.arg.isEmpty() || d.arg2.isEmpty()) return null

        return when (d.kind) {
            DiagKind.NameUnlinked -> Ends(d.arg2, d.arg)
            DiagKind.MissingProxy, DiagKind.MissingPolicy, DiagKind.MissingProvider, DiagKind.MissingRuleSet -> Ends(d.arg, d.arg2)
            else -> null
        }
    }

    /** The linked choices of [diagnostic] put before the ordinary ones in [base] (the same rename choice is dropped from them). */
    fun merge(text: String, diagnostic: Diagnostic, base: FixPlan?): FixPlan? {
        val e = ends(diagnostic) ?: return base
        val linked = candidates(text, e, diagnostic)

        if (linked.isEmpty()) return base

        val rest = base?.candidates.orEmpty().filterNot {
            it.description.kind == FixDescriptionKind.Rename && it.description.newName == e.defined
        }

        return FixPlan(linked + rest, null)
    }

    private fun candidates(text: String, e: Ends, diagnostic: Diagnostic): List<FixCandidate> {
        val links = YamlLint.links(text)
        val refs = links.refs.filter { it.name == e.missing }
        val first = refs.firstOrNull() ?: return emptyList()
        val refKinds = if (first.kind == "proxy" || first.kind == "policy") setOf("proxy", "policy") else setOf(first.kind)
        val pool = when (first.kind) {
            "proxy", "policy" -> links.names
            "use" -> links.providers
            else -> links.ruleProviders
        }

        if (pool.containsKey(e.missing)) return emptyList()

        val definitionLine = pool[e.defined] ?: return emptyList()
        val users = refs.filter { it.kind in refKinds }
        val lines = YamlFix.splitLines(text)
        val result = ArrayList<FixCandidate>()

        if (first.kind == "proxy" || first.kind == "policy") {
            renameDefinition(lines, definitionLine, e, users.map { it.line }.distinct().size)?.let { result += it }
        }

        changeReferences(lines, users, e, definitionLine)?.let { result += it }

        return result.filter { YamlFix.validated(text, diagnostic, it) }
    }

    private fun renameDefinition(lines: List<YamlFix.SourceLine>, definitionLine: Int, e: Ends, places: Int): FixCandidate? {
        val line = lines.getOrNull(definitionLine) ?: return null
        val value = YamlRename.definitionValue(line.text, e.defined) ?: return null
        val change = YamlRename.Change(line.start + value.start, line.start + value.end, YamlRename.encode(e.missing, value.quote))

        return FixCandidate(
            listOf(change),
            FixDescription(
                FixDescriptionKind.LinkedRename,
                newName = e.missing,
                oldName = e.defined,
                count = places,
                definitionLine = definitionLine + 1,
                renameDefinition = true,
            ),
        )
    }

    private fun changeReferences(
        lines: List<YamlFix.SourceLine>,
        users: List<YamlLint.Link>,
        e: Ends,
        definitionLine: Int,
    ): FixCandidate? {
        val changes = ArrayList<YamlRename.Change>()

        for ((number, onLine) in users.groupBy { it.line }) {
            val line = lines.getOrNull(number) ?: return null
            val found = YamlRename.occurrences(line.text, e.missing)

            if (onLine.size != 1 || found.size != 1) return null // not uniquely located: offer nothing rather than guess

            val range = found.single()
            val quote = YamlRename.quoteAt(line.text, range.start, range.end)

            changes += YamlRename.Change(line.start + range.start, line.start + range.end, YamlRename.encode(e.defined, quote))
        }

        if (changes.isEmpty()) return null

        return FixCandidate(
            changes,
            FixDescription(
                FixDescriptionKind.LinkedRename,
                newName = e.defined,
                oldName = e.missing,
                count = changes.size,
                definitionLine = definitionLine + 1,
                renameDefinition = false,
            ),
        )
    }
}
