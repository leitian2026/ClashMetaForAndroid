package com.github.kr328.clash.design.custom.editor

import android.text.Editable
import android.text.TextWatcher
import com.github.kr328.clash.design.R

// CUSTOM (changes.md #182, details/182.md): watches the editor for a one-line edit on a "uuid:" line and, once the typing
// has stopped, fills in the x-padding lines derived from it (YamlUuidSync). It only reads the editor's public state and
// uses its own watcher, so CodeEditText stays as it is. Loading, undo, redo and the editor's own edits cancel it.
class EditorUuidSync(private val editor: CodeEditText, private val notify: (String) -> Unit) : TextWatcher {
    private var line = -1 // the 0-based line of the uuid edited last; -1 for none
    private var start = 0
    private var removedNewlines = 0
    private var addedNewlines = 0
    private var syncing = false
    private val fire = Runnable { sync() }

    init {
        editor.addTextChangedListener(this)
    }

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        removedNewlines = if (syncing || count == 0) 0 else s.subSequence(start, start + count).count { it == '\n' }
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
        this.start = start
        addedNewlines = if (syncing || count == 0) 0 else s.subSequence(start, start + count).count { it == '\n' }
    }

    override fun afterTextChanged(s: Editable) {
        if (syncing) return

        if (editor.isProgrammaticEdit || !editor.lintEnabled || editor.readOnly || editor.isWindowed) {
            cancel()

            return
        }

        val at = editor.lineIndexAt(start)
        val shift = addedNewlines - removedNewlines

        if (shift != 0 && line >= 0 && at < line) line += shift // lines were added or removed above the pending uuid
        if (addedNewlines != 0 || removedNewlines != 0) return // a one-line edit only: never a paste of several lines

        var a = start
        var b = start

        while (a > 0 && s[a - 1] != '\n') a--
        while (b < s.length && s[b] != '\n') b++

        if (b - a > 4000 || !YamlUuidSync.isUuidLine(s.subSequence(a, b).toString())) return

        line = at
        editor.removeCallbacks(fire)
        editor.postDelayed(fire, 900) // once, after the typing stopped: not a timer that keeps running
    }

    private fun cancel() {
        line = -1
        editor.removeCallbacks(fire)
    }

    // one undo step: the span from the first to the last changed line is replaced at once
    private fun sync() {
        val at = line

        line = -1

        val t = editor.text

        if (at < 0 || t == null || editor.readOnly || editor.isWindowed) return

        val snapshot = editor.fullText()
        val plan = try {
            YamlUuidSync.plan(snapshot, at)
        } catch (_: Throwable) {
            null
        } ?: return
        val first = plan.changes.minOf { it.start }
        val last = plan.changes.maxOf { it.end }
        val changed = YamlRename.apply(snapshot, plan.changes)
        val delta = changed.length - snapshot.length
        val slice = changed.substring(first, last + delta)
        val from = editor.selectionStart
        val to = editor.selectionEnd

        fun moved(o: Int): Int = when {
            o <= first -> o
            o >= last -> o + delta
            else -> minOf(o, first + slice.length)
        }

        syncing = true
        editor.undo.seal()
        t.replace(first, last, slice)
        editor.undo.seal()
        syncing = false

        if (from >= 0) editor.setSelection(moved(from).coerceIn(0, t.length), moved(to).coerceIn(0, t.length))

        notify(editor.context.getString(R.string.editor_uuid_synced, plan.names.joinToString(", ")))
    }
}
