package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.CloneAppKey

object CloneAppKeyTests {
    fun run() {
        check(CloneAppKey.make("a.b", 0, 0) == "a.b", "cloneKey: own user keeps plain package")
        check(CloneAppKey.make("a.b", 999, 0) == "a.b:999", "cloneKey: clone gets user suffix")
        check(CloneAppKey.make("a.b", 10, 10) == "a.b", "cloneKey: running inside a secondary user is own user")
        check(CloneAppKey.packageOf("a.b:999") == "a.b", "cloneKey: package of clone key")
        check(CloneAppKey.packageOf("a.b") == "a.b", "cloneKey: package of plain key")
        check(CloneAppKey.userIdOf("a.b:999", 0) == 999, "cloneKey: user of clone key")
        check(CloneAppKey.userIdOf("a.b", 0) == 0, "cloneKey: plain key is own user")
        check(CloneAppKey.userIdOf("a.b:x", 0) == 0, "cloneKey: bad suffix falls back to own user")
        check(
            CloneAppKey.packages(listOf("a.b", "a.b:999", "c.d")) == setOf("a.b", "c.d"),
            "cloneKey: original and clone collapse to one package",
        )
    }
}
