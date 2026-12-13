package com.github.kr328.clash.design.custom.editor

object YamlLinkTests {
    // the definition keeps the old name, the places that use it were renamed
    private const val HALF = "proxies:\n  - name: 谷歌专用\n    type: direct\nproxy-groups:\n  - name: 谷歌\n    type: select\n" +
        "    proxies: [专用]\nrules:\n  - DOMAIN-SUFFIX,claude.ai,专用\n  - MATCH,谷歌\n"

    fun run() {
        val found = YamlLint.run(HALF)
        val group = found.first { it.kind == DiagKind.MissingProxy }
        val rule = found.first { it.kind == DiagKind.MissingPolicy }
        val definition = found.firstOrNull { it.kind == DiagKind.NameUnlinked }

        check(group.arg2 == "谷歌专用" && group.other == 2 && group.related == listOf(1, 8),
            "YamlLink missing reference names the similar unused definition and every other line")
        check(rule.arg2 == "谷歌专用" && rule.related == listOf(1, 6), "YamlLink rule reference lists the other lines")
        check(definition != null && definition.line == 1 && definition.arg == "谷歌专用" && definition.arg2 == "专用" &&
            definition.related == listOf(6, 8), "YamlLink marks the definition that nothing uses")

        // the other way round: the definition was renamed, the references were not
        val reverse = "proxies:\n  - name: 专用\n    type: direct\nproxy-groups:\n  - name: g\n    type: select\n    proxies: [谷歌专用]\n"
        check(YamlLint.run(reverse).any { it.kind == DiagKind.NameUnlinked && it.arg == "专用" && it.arg2 == "谷歌专用" },
            "YamlLink also pairs a renamed definition with the old references")

        // no pair when the similar definition is still used, when there is no similar one, or when two names want it
        val used = "proxies:\n  - name: 谷歌专用\n    type: direct\nproxy-groups:\n  - name: g\n    type: select\n" +
            "    proxies: [谷歌专用, 专用]\n"
        check(YamlLint.run(used).none { it.kind == DiagKind.NameUnlinked }, "YamlLink leaves a definition that is still used alone")
        val unrelated = "proxies:\n  - name: alpha\n    type: direct\nproxy-groups:\n  - name: g\n    type: select\n    proxies: [zzzzzz]\n"
        check(YamlLint.run(unrelated).none { it.kind == DiagKind.NameUnlinked } &&
            YamlLint.run(unrelated).first { it.kind == DiagKind.MissingProxy }.arg2.isEmpty(), "YamlLink pairs nothing without a similar name")
        val two = "proxies:\n  - name: 谷歌专用\n    type: direct\nproxy-groups:\n  - name: g\n    type: select\n    proxies: [专用, 专 用]\n"
        check(YamlLint.run(two).none { it.kind == DiagKind.NameUnlinked }, "YamlLink does not guess when two missing names fit one definition")

        // repairs, from either end
        for (start in listOf(group, definition!!)) {
            val plan = YamlFix.plan(HALF, start)
            val linked = plan?.candidates.orEmpty().filter { it.description.kind == FixDescriptionKind.LinkedRename }

            check(linked.size == 2 && plan?.defaultSelectedIndex == null, "YamlFix half-done rename offers two choices and selects none")

            val toNew = linked.firstOrNull { it.description.renameDefinition }
            val toOld = linked.firstOrNull { !it.description.renameDefinition }

            if (toNew != null) {
                val fixed = YamlRename.apply(HALF, toNew.changes)
                check(fixed.contains("- name: 专用\n") && toNew.description.count == 2, "YamlFix renames the definition to the name in use")
                check(YamlLint.run(fixed).none { it.kind == DiagKind.MissingProxy || it.kind == DiagKind.MissingPolicy ||
                    it.kind == DiagKind.NameUnlinked }, "YamlFix definition rename clears every mark")
            } else check(false, "YamlFix has a definition rename choice")

            if (toOld != null) {
                val fixed = YamlRename.apply(HALF, toOld.changes)
                check(fixed.contains("proxies: [谷歌专用]") && fixed.contains("claude.ai,谷歌专用") && toOld.changes.size == 2,
                    "YamlFix changes every reference back to the defined name")
                check(YamlLint.run(fixed).none { it.kind == DiagKind.MissingProxy || it.kind == DiagKind.MissingPolicy ||
                    it.kind == DiagKind.NameUnlinked }, "YamlFix reference change clears every mark")
            } else check(false, "YamlFix has a reference change choice")
        }

        // the problem list shows one entry for the whole rename
        val entries = YamlProblemGroups.group(found)
        check(entries.size == 1 && entries[0].lines == listOf(1, 6, 8) && entries[0].primary.kind == DiagKind.MissingProxy &&
            entries[0].isLinked, "YamlProblemGroups folds the lines of one half-done rename into one entry")
        check(YamlProblemGroups.count(YamlLint.run("port: 1\nport: 2\n")) == 1, "YamlProblemGroups keeps an ordinary problem as its own entry")

        check(YamlNameMatch.similar("专用", "谷歌专用") && YamlNameMatch.similar("代理", "🌐 代理") &&
            YamlNameMatch.similar("Node 1", "node1") && !YamlNameMatch.similar("专用", "谷歌"),
            "YamlNameMatch similar names")
    }
}
