package com.github.kr328.clash.design.custom.editor

import android.content.Context
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// CUSTOM: #177 (not upstream): displays the editor's YAML problem list and owns its descriptions.
interface EditorProblemsHost {
    fun problemContext(): Context
    fun problemItems(): List<Diagnostic>
    fun selectProblem(diagnostic: Diagnostic)
    fun currentProblemText(): String
    fun canReplaceProblemText(): Boolean
    fun replaceProblemText(replacement: String): Boolean
    fun refreshProblemUi()
    fun launchProblemTask(task: suspend () -> Unit)
    fun jumpToProblemLine(line: Int)
    fun showProblemToast(message: String)
}

class EditorProblemsDialog(private val host: EditorProblemsHost) {
    private val context get() = host.problemContext()

    fun describe(d: Diagnostic): String = when (d.kind) {
        DiagKind.Tab -> context.getString(R.string.editor_problem_tab)
        DiagKind.IndentDeeper -> context.getString(R.string.editor_problem_deeper)
        DiagKind.IndentMisaligned -> context.getString(R.string.editor_problem_misaligned)
        DiagKind.DupKey -> context.getString(R.string.editor_problem_dup_key, d.arg, d.other)
        DiagKind.DupName -> context.getString(R.string.editor_problem_dup_name, d.arg, d.other)
        DiagKind.MissingProxy -> missing(d, R.string.editor_problem_missing_proxy)
        DiagKind.MissingPolicy -> missing(d, R.string.editor_problem_missing_policy)
        DiagKind.MissingProvider -> missing(d, R.string.editor_problem_missing_provider)
        DiagKind.MissingRuleSet -> missing(d, R.string.editor_problem_missing_ruleset)
        DiagKind.NameUnlinked -> context.getString(R.string.editor_problem_linked_def, d.arg, d.arg2, lineList(d.related))
    }

    // a reference that is not defined; when a similar name is defined and unused, say that a rename was done halfway
    private fun missing(d: Diagnostic, plain: Int): String =
        if (d.arg2.isEmpty()) {
            context.getString(plain, d.arg)
        } else {
            context.getString(R.string.editor_problem_linked_ref, d.arg, d.other, d.arg2, lineList((d.related + d.line).distinct().sorted()))
        }

    private fun lineList(lines: List<Int>): String = lines.joinToString(", ") { (it + 1).toString() }

    private fun entryText(e: ProblemEntry): String =
        if (e.isLinked) {
            context.getString(
                R.string.editor_problem_item_lines,
                lineList(e.lines),
                context.getString(R.string.editor_problem_linked_group, e.primary.arg, e.primary.other, e.primary.arg2),
            )
        } else {
            context.getString(R.string.editor_problem_item, e.primary.line + 1, describe(e.primary))
        }

    fun showProblems() {
        val all = host.problemItems()
        if (all.isEmpty()) {
            host.showProblemToast(context.getString(R.string.editor_problems_none))
            return
        }
        val entries = YamlProblemGroups.group(all) // the lines of one half-done rename are one entry
        val shown = entries.take(300)
        val items = shown.map { entryText(it) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.editor_problems_title, entries.size, shown.size))
            .setItems(items) { _, which -> host.selectProblem(shown[which].primary) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
