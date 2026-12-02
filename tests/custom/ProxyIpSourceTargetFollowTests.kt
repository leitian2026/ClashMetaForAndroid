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
}
