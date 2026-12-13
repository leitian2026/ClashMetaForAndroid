package com.github.kr328.clash.design.custom.editor

object YamlUuidSyncTests {
    private const val UUID = "849eb141-aa03-427f-93a1-c4e09a57c9d1"

    private fun defaults(header: String, key: String, uuid: String = UUID) =
        "proxy-defaults: &p\n  type: vless\n  uuid: $uuid   #note\n  xhttp-opts:\n    path: /x\n" +
            "    x-padding-header: $header # UUID first\n    x-padding-key: $key # UUID last\n    mode: stream-one\nproxies:\n  - name: a\n"

    fun run() {
        // the example from the editor: both lines are filled, comments stay
        val old = defaults("aaaaaa", "_bbbbbb")
        val plan = YamlUuidSync.plan(old, 2)
        check(plan != null && plan.names == listOf("x-padding-header", "x-padding-key"), "YamlUuidSync fills both existing lines")
        val done = YamlRename.apply(old, plan!!.changes)
        check(done.contains("x-padding-header: 49eb14 # UUID first\n") && done.contains("x-padding-key: _4e09a5 # UUID last\n"),
            "YamlUuidSync values are characters 2-7 of the first and last segment, comments kept")
        check(YamlUuidSync.plan(done, 2) == null, "YamlUuidSync has nothing to do when the lines already match")

        // quotes are kept; only the lines that exist are changed; nothing is added
        val quoted = defaults("\"x\"", "'y'")
        check(YamlRename.apply(quoted, YamlUuidSync.plan(quoted, 2)!!.changes).contains("x-padding-header: \"49eb14\""), "YamlUuidSync keeps double quotes")
        check(YamlRename.apply(quoted, YamlUuidSync.plan(quoted, 2)!!.changes).contains("x-padding-key: '_4e09a5'"), "YamlUuidSync keeps single quotes")
        val onlyKey = "node:\n  uuid: $UUID\n  x-padding-key: old\n"
        val onlyKeyPlan = YamlUuidSync.plan(onlyKey, 1)
        check(onlyKeyPlan != null && onlyKeyPlan.names == listOf("x-padding-key") &&
            !YamlRename.apply(onlyKey, onlyKeyPlan.changes).contains("x-padding-header"), "YamlUuidSync changes only the line that exists and adds none")
        check(YamlUuidSync.plan("node:\n  uuid: $UUID\n  port: 1\n", 1) == null, "YamlUuidSync adds nothing when neither line exists")

        // an empty value is filled, a comment after it stays separated
        val empty = "n:\n  uuid: $UUID\n  x-padding-header:\n  x-padding-key: # c\n"
        val emptyDone = YamlRename.apply(empty, YamlUuidSync.plan(empty, 1)!!.changes)
        check(emptyDone.contains("x-padding-header: 49eb14\n") && emptyDone.contains("x-padding-key: _4e09a5 # c"), "YamlUuidSync fills empty values")

        // not a finished uuid, or not a uuid line: nothing
        check(YamlUuidSync.plan(defaults("a", "b", "849eb141-aa03-427f-93a1-c4e09a57c9d"), 2) == null, "YamlUuidSync waits for a complete uuid")
        check(YamlUuidSync.plan(old, 1) == null, "YamlUuidSync ignores a line that is not a uuid line")
        check(YamlUuidSync.isUuidLine("  - uuid: x") && !YamlUuidSync.isUuidLine("  uuid-x: x") && !YamlUuidSync.isUuidLine("# uuid: x"),
            "YamlUuidSync recognises only a uuid key")

        // another node's lines are never touched
        val two = "proxies:\n  - name: a\n    uuid: $UUID\n    x-padding-key: old1\n  - name: b\n    uuid: 11111111-2222-3333-4444-555555555555\n    x-padding-key: old2\n"
        val twoDone = YamlRename.apply(two, YamlUuidSync.plan(two, 2)!!.changes)
        check(twoDone.contains("x-padding-key: _4e09a5\n") && twoDone.contains("x-padding-key: old2"), "YamlUuidSync keeps to the node block of the edited uuid")
        val dash = "proxies:\n  - uuid: $UUID\n    x-padding-key: old1\n  - uuid: 11111111-2222-3333-4444-555555555555\n    x-padding-key: old2\n"
        val dashDone = YamlRename.apply(dash, YamlUuidSync.plan(dash, 3)!!.changes)
        check(dashDone.contains("x-padding-key: old1") && dashDone.contains("x-padding-key: _555555"), "YamlUuidSync with a uuid on the dash line owns only its own item")

        // two uuid keys in one block, or two lines of one name: do not guess
        check(YamlUuidSync.plan("n:\n  uuid: $UUID\n  a:\n    uuid: $UUID\n  x-padding-key: o\n", 1) == null, "YamlUuidSync skips a block with two uuid keys")
        check(YamlUuidSync.plan("n:\n  uuid: $UUID\n  x-padding-key: o\n  w:\n    x-padding-key: p\n", 1) == null, "YamlUuidSync skips two lines of one name")
    }
}
