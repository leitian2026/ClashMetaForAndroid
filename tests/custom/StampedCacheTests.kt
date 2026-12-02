package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.FileStamp
import com.github.kr328.clash.common.custom.IssuesInputKey
import com.github.kr328.clash.common.custom.RenderGate
import com.github.kr328.clash.common.custom.StampedValue
import java.io.File
import java.nio.file.Files

object StampedCacheTests {
    fun run() {
        fileStamp()
        stampedValue()
        renderGate()
        inputKey()
    }

    private fun fileStamp() {
        val dir = Files.createTempDirectory("stamp-test").toFile()
        try {
            val a = File(dir, "a.json")
            val b = File(dir, "b.json")
            check(FileStamp.of(a) == "a.json:-", "stamp: missing file has its own stable marker")
            check(FileStamp.ofAll(emptyList()) == "", "stamp: no files give an empty marker")

            a.writeText("one")
            a.setLastModified(1_000_000L)
            val first = FileStamp.of(a)
            check(first == FileStamp.of(a), "stamp: untouched file keeps its marker")
            check(first != FileStamp.of(File(dir, "missing.json")), "stamp: existing and missing differ")

            a.writeText("three")
            a.setLastModified(1_000_000L)
            check(FileStamp.of(a) != first, "stamp: a different length changes the marker")

            val sameLength = FileStamp.of(a)
            a.setLastModified(2_000_000L)
            check(FileStamp.of(a) != sameLength, "stamp: a different modified time changes the marker")

            b.writeText("x")
            b.setLastModified(3_000_000L)
            check(
                FileStamp.ofAll(listOf(a, b)) == FileStamp.ofAll(listOf(b, a)),
                "stamp: the order of the files does not matter",
            )
            check(
                FileStamp.ofAll(listOf(a, b)) != FileStamp.ofAll(listOf(a)),
                "stamp: an extra file changes the marker",
            )
            val both = FileStamp.ofAll(listOf(a, b))
            b.delete()
            check(FileStamp.ofAll(listOf(a, b)) != both, "stamp: a file that disappeared changes the marker")
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun stampedValue() {
        val cache = StampedValue<String?>()
        var loads = 0
        fun get(stamp: String, value: String?) = cache.get(stamp) { loads++; value }

        check(get("s1", "A") == "A" && loads == 1, "cache: first get loads")
        check(get("s1", "B") == "A" && loads == 1, "cache: same stamp does not load again")
        check(get("s2", "B") == "B" && loads == 2, "cache: a new stamp loads again")
        check(get("s2", "C") == "B" && loads == 2, "cache: the new value is kept for its stamp")

        check(get("s3", null) == null && loads == 3, "cache: a null value is cached too")
        check(get("s3", "D") == null && loads == 3, "cache: a cached null is not loaded again")

        var thrown = false
        try {
            cache.get("s4") { loads++; throw IllegalStateException("read failed") }
        } catch (_: IllegalStateException) {
            thrown = true
        }
        check(thrown && loads == 4, "cache: a failing loader reaches the caller")
        check(get("s3", "E") == null && loads == 4, "cache: a failing loader keeps the previous value and stamp")
        check(get("s4", "F") == "F" && loads == 5, "cache: the stamp of a failed load is not remembered")

        val never = StampedValue<Int>()
        check(never.get("") { 7 } == 7, "cache: an empty stamp still loads the first time")
    }

    private fun renderGate() {
        val gate = RenderGate<String>()
        check(gate.needsRender("a"), "gate: nothing drawn yet needs a drawing")
        check(gate.needsRender("a"), "gate: a key that was never confirmed as drawn is still pending")
        gate.rendered("a")
        check(!gate.needsRender("a"), "gate: the same key as the last drawing is skipped")
        check(gate.needsRender("b"), "gate: a different key needs a drawing")
        gate.rendered("b")
        check(gate.needsRender("a"), "gate: going back to an older key needs a drawing")
        check(!gate.needsRender("b"), "gate: only the last drawn key is remembered")
    }

    private fun inputKey() {
        fun key(
            running: Boolean = true,
            raw: String? = "{}",
            failed: String? = null,
            identity: String = "i",
            rule: String = "r",
            switch: String = "s",
            guard: String = "g",
        ) = IssuesInputKey(running, raw, failed, identity, rule, switch, guard)

        check(key() == key(), "key: equal inputs are equal")
        check(key(raw = String(charArrayOf('{', '}'))) == key(), "key: the core text is compared by content")
        check(key() != key(running = false), "key: running state matters")
        check(key() != key(raw = "{\"active\":1}"), "key: a different core text matters")
        check(key() != key(raw = null), "key: a missing core text matters")
        check(key() != key(failed = "boom"), "key: a read failure matters")
        check(key() != key(identity = "i2"), "key: the network identity file matters")
        check(key() != key(rule = "r2"), "key: the saved rule files matter")
        check(key() != key(switch = "s2"), "key: the automatic-switch file matters")
        check(key() != key(guard = "g2"), "key: the update-guard files matter")

        val gate = RenderGate<IssuesInputKey>()
        gate.rendered(key())
        check(!gate.needsRender(key()), "key+gate: an identical refresh is skipped")
        check(gate.needsRender(key(identity = "i2")), "key+gate: a changed file redraws")
    }
}
