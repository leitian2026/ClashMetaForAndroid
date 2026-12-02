package custom

import com.github.kr328.clash.common.custom.ProxyIpSourceTargetFollow

fun proxyIpSourceTargetFollowTests() {
    val targets = listOf("a", "b")
    fun next(
        following: Boolean = true, active: String? = "b", last: String? = "a",
        selected: String? = "a", force: Boolean = false,
    ) = ProxyIpSourceTargetFollow.nextTarget(following, active, last, targets, selected, force)

    check(next() == "b") { "active changed to another target switches" }
    check(next(following = false) == null) { "pinned target never follows" }
    check(next(active = null) == null) { "no active profile keeps the page" }
    check(next(active = "url", last = "a") == null) { "active subscription keeps the previous target" }
    check(next(active = "b", last = "b") == null) { "unchanged active profile does not reset the page" }
    check(next(active = "b", last = "b", selected = "a", force = true) == "b") { "choosing auto switches at once" }
    check(next(active = "a", last = "b", selected = "a") == null) { "already shown target is not reloaded" }
    check(next(active = "a", last = "a", selected = "a", force = true) == null) { "forced but already shown stays" }
    check(next(active = "url", last = "a", force = true) == null) { "forced with a subscription active stays" }

    check(ProxyIpSourceTargetFollow.activeChanged("b", "a", false)) { "a changed active profile reloads the lists" }
    check(!ProxyIpSourceTargetFollow.activeChanged("a", "a", false)) { "an unchanged active profile does not reload" }
    check(ProxyIpSourceTargetFollow.activeChanged("a", "a", true)) { "choosing auto reloads once" }
    check(!ProxyIpSourceTargetFollow.activeChanged(null, "a", true)) { "no active profile never reloads" }

    check(ProxyIpSourceTargetFollow.holding(true, "url", targets)) { "active subscription is held" }
    check(!ProxyIpSourceTargetFollow.holding(true, "a", targets)) { "active target is not held" }
    check(!ProxyIpSourceTargetFollow.holding(false, "url", targets)) { "pinned target is never held" }
    check(!ProxyIpSourceTargetFollow.holding(true, null, targets)) { "no active profile is not held" }

    check(ProxyIpSourceTargetFollow.defaultSourceId(listOf("s1"), "s9") == "s1") { "the only subscription wins" }
    check(ProxyIpSourceTargetFollow.defaultSourceId(listOf("s1", "s2"), "s2") == "s2") { "several: the recent one" }
    check(ProxyIpSourceTargetFollow.defaultSourceId(listOf("s1", "s2"), "gone") == null) { "a vanished recent one is ignored" }
    check(ProxyIpSourceTargetFollow.defaultSourceId(emptyList(), "s1") == null) { "no subscription, no default" }

    val key = ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("US", "JP"), "3", mapOf("n" to setOf("US", "JP"), "m" to setOf("DE")), true)
    check(key == ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("JP", "US"), "3", mapOf("m" to setOf("DE"), "n" to setOf("JP", "US")), true)) { "order does not make a draft dirty" }
    check(key != ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("US"), "3", mapOf("n" to setOf("US", "JP"), "m" to setOf("DE")), true)) { "a removed country is a change" }
    check(key != ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("US", "JP"), "4", mapOf("n" to setOf("US", "JP"), "m" to setOf("DE")), true)) { "another count is a change" }
    check(key != ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("US", "JP"), "3", mapOf("n" to setOf("US", "JP"), "m" to setOf("FR")), true)) { "another node country is a change" }
    check(key != ProxyIpSourceTargetFollow.draftKey("s1", linkedSetOf("US", "JP"), "3", mapOf("n" to setOf("US", "JP"), "m" to setOf("DE")), false)) { "a flag flip is a change" }
    check(ProxyIpSourceTargetFollow.draftKey("a", "b") != ProxyIpSourceTargetFollow.draftKey("ab", "")) { "parts stay separate" }

    check(ProxyIpSourceTargetFollow.ruleTargetIdOf("custom_ip_source_abc.json") == "abc") { "rule file name gives the target id" }
    check(ProxyIpSourceTargetFollow.ruleTargetIdOf("custom_ip_source_abc.json.tmp") == null) { "temporary file is not a rule" }
    check(ProxyIpSourceTargetFollow.ruleTargetIdOf("custom_ip_source_.json") == null) { "empty id is not a rule" }
    check(ProxyIpSourceTargetFollow.ruleTargetIdOf("other_abc.json") == null) { "other files are not rules" }

    val servers = setOf("s1", "s2")
    check(ProxyIpSourceTargetFollow.groupHoldsTarget("Selector", sequenceOf("x", "s2"), servers)) { "selector with a target node holds it" }
    check(!ProxyIpSourceTargetFollow.groupHoldsTarget("URLTest", sequenceOf("s1"), servers)) { "other group types never hold it" }
    check(!ProxyIpSourceTargetFollow.groupHoldsTarget("Selector", sequenceOf("x", "y"), servers)) { "selector without a target node does not" }
    check(!ProxyIpSourceTargetFollow.groupHoldsTarget("Selector", emptySequence(), servers)) { "empty group does not" }
    check(!ProxyIpSourceTargetFollow.groupHoldsTarget("Selector", sequenceOf("s1"), emptySet())) { "no target nodes never match" }
}
