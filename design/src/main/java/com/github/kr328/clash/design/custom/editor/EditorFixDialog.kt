package com.github.kr328.clash.design.custom.editor

import android.content.Context
import com.github.kr328.clash.design.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// CUSTOM: #177 (not upstream): presentation only; planning and applying stay with the host.
class EditorFixDialog(
    private val context: Context,
    private val line: Int,
    private val problemDescription: String,
    private val plan: FixPlan,
    private val onApply: (FixCandidate) -> Unit,
    private val onJump: () -> Unit,
    // CUSTOM: the lines of a half-done rename; "go to line" then steps through them without closing the dialog
    private val jumpLines: List<Int> = emptyList(),
    private val onJumpLine: (Int) -> Unit = {},
) {
    fun show() {
        if (plan.candidates.isEmpty()) return
        var selected = plan.defaultSelectedIndex
        val labels = plan.candidates.map(::describe).toTypedArray()
        var alert: androidx.appcompat.app.AlertDialog? = null
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.editor_fix_title, line + 1))
            .setMessage(
                problemDescription + if (plan.candidates.size == 1) {
                    "\n\n" + labels[0]
                } else {
                    ""
                },
            )
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.editor_fix_jump) { _, _ -> onJump() }
            .setPositiveButton(R.string.editor_fix_apply) { _, _ ->
                selected?.let { plan.candidates.getOrNull(it)?.let(onApply) }
            }

        if (plan.candidates.size > 1 || selected == null) {
            builder.setSingleChoiceItems(labels, selected ?: -1) { _, which ->
                selected = which
                alert?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
            }
        }
        val dialog = builder.create()
        alert = dialog
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled = selected != null
            if (jumpLines.size > 1) stepThroughLines(dialog)
        }
        dialog.show()
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled = selected != null
    }

    private fun stepThroughLines(dialog: androidx.appcompat.app.AlertDialog) {
        val button = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)
        var next = 0

        fun label() {
            button.text = context.getString(R.string.editor_fix_next_line, jumpLines[next] + 1)
        }

        label()
        button.setOnClickListener {
            onJumpLine(jumpLines[next])
            next = (next + 1) % jumpLines.size
            label()
        }
    }

    private fun describe(candidate: FixCandidate): String {
        val value = candidate.description
        return when (value.kind) {
            FixDescriptionKind.Tabs -> context.getString(R.string.editor_fix_tabs, value.tabLines, value.tabWidth)
            FixDescriptionKind.Indent -> context.getString(
                if (value.movedLines == 0) R.string.editor_fix_indent_single else R.string.editor_fix_indent,
                value.oldIndent,
                value.newIndent,
                value.movedLines,
            )
            FixDescriptionKind.Rename -> context.getString(
                if (value.builtIn) R.string.editor_fix_rename_builtin else R.string.editor_fix_rename,
                value.newName,
                value.definitionLine,
            )
            FixDescriptionKind.DeleteLine -> context.getString(R.string.editor_fix_delete, value.deletedLine)
            FixDescriptionKind.LinkedRename -> context.getString(
                if (value.renameDefinition) R.string.editor_fix_link_def else R.string.editor_fix_link_refs,
                value.count,
                value.oldName,
                value.newName,
                value.definitionLine,
            )
        }
    }
}
