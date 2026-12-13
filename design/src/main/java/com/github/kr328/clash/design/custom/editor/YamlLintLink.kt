package com.github.kr328.clash.design.custom.editor

// CUSTOM (changes.md #177): finds a rename that was done halfway. A reference whose name is not defined is paired with a
// defined name that nothing uses and that looks like it (the names of the two ends are written to both), so the editor can
// mark every place involved and say why. A pair is only made when exactly one such definition exists.
internal object YamlLintLink {
    private class Space(val refKinds: Set<String>, val diagKinds: Set<DiagKind>, val pool: Map<String, Int>)

    private val missingKinds = setOf(
        DiagKind.MissingProxy, DiagKind.MissingPolicy, DiagKind.MissingProvider, DiagKind.MissingRuleSet,
    )

    fun enrich(
        diags: MutableList<Diagnostic>,
        refs: List<YamlLint.Link>,
        names: Map<String, Int>,
        providers: Map<String, Int>,
        ruleProviders: Map<String, Int>,
    ) {
        if (diags.none { it.kind in missingKinds }) return

        val extra = ArrayList<Diagnostic>()
        val spaces = listOf(
            Space(setOf("proxy", "policy"), setOf(DiagKind.MissingProxy, DiagKind.MissingPolicy), names),
            Space(setOf("use"), setOf(DiagKind.MissingProvider), providers),
            Space(setOf("ruleset"), setOf(DiagKind.MissingRuleSet), ruleProviders),
        )

        for (space in spaces) enrichSpace(space, diags, refs, extra)

        diags.addAll(extra)
    }

    private fun enrichSpace(space: Space, diags: MutableList<Diagnostic>, refs: List<YamlLint.Link>, extra: MutableList<Diagnostic>) {
        val missing = diags.filter { it.kind in space.diagKinds }.map { it.arg }.distinct()
        if (missing.isEmpty()) return

        val used = refs.filter { it.kind in space.refKinds }.mapTo(HashSet()) { it.name }
        val unused = space.pool.keys.filter { it !in used && it !in YamlLint.builtin }
        if (unused.isEmpty()) return

        val pairs = LinkedHashMap<String, String>()

        for (name in missing) {
            val candidates = unused.filter { YamlNameMatch.similar(name, it) }
            if (candidates.size == 1) pairs[name] = candidates[0]
        }

        val claimed = pairs.values.groupingBy { it }.eachCount() // a definition wanted by two missing names is ambiguous

        for ((name, defined) in pairs) {
            if (claimed[defined] != 1) continue

            val definitionLine = space.pool.getValue(defined)
            val refLines = refs.filter { it.name == name && it.kind in space.refKinds }.map { it.line }.distinct().sorted()

            for (i in diags.indices) {
                val d = diags[i]

                if (d.kind in space.diagKinds && d.arg == name) {
                    val others = (refLines + definitionLine).filter { it != d.line }.distinct().sorted()

                    diags[i] = Diagnostic(d.line, d.severity, d.kind, d.arg, definitionLine + 1, defined, others)
                }
            }

            extra += Diagnostic(definitionLine, 1, DiagKind.NameUnlinked, defined, 0, name, refLines)
        }
    }
}
