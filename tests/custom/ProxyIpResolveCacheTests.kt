package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpResolveCache

object ProxyIpResolveCacheTests { // #180 policy B
    fun run() {
        val cache = ProxyIpResolveCache()
        val stamp = ProxyIpResolveCache.Stamp("src", 100L, 2000L)
        check(cache.lookup(stamp, listOf("a.example")).isEmpty(), "empty cache returns nothing")

        cache.store(stamp, mapOf("a.example" to listOf("1.1.1.1"), "b.example" to emptyList()))
        val hit = cache.lookup(stamp, listOf("a.example", "b.example", "c.example"))
        check(hit == mapOf("a.example" to listOf("1.1.1.1")), "only non-empty results are cached and only wanted domains return")

        cache.store(stamp, mapOf("c.example" to listOf("3.3.3.3")))
        check(cache.lookup(stamp, listOf("a.example", "c.example")).size == 2, "later stores add to the same source entry")

        check(cache.lookup(stamp.copy(modified = 101L), listOf("a.example")).isEmpty(), "changed source stamp drops the entry")
        check(cache.lookup(stamp, listOf("a.example")).isEmpty(), "dropped entry stays gone")

        cache.store(stamp, mapOf("a.example" to listOf("1.1.1.1")))
        cache.store(stamp.copy(sourceKey = "other"), mapOf("a.example" to listOf("2.2.2.2")))
        cache.clear("src")
        check(cache.lookup(stamp, listOf("a.example")).isEmpty(), "clear removes one source")
        check(cache.lookup(stamp.copy(sourceKey = "other"), listOf("a.example")).isNotEmpty(), "clear keeps other sources")
        cache.clearAll()
        check(cache.lookup(stamp.copy(sourceKey = "other"), listOf("a.example")).isEmpty(), "clearAll removes everything")

        val small = ProxyIpResolveCache(maxDomainsPerSource = 2)
        small.store(stamp, mapOf("a" to listOf("1.1.1.1"), "b" to listOf("2.2.2.2"), "c" to listOf("3.3.3.3")))
        check(small.lookup(stamp, listOf("a", "b", "c")).size == 2, "per-source domain count is bounded")
        small.store(stamp, mapOf("a" to listOf("9.9.9.9")))
        check(small.lookup(stamp, listOf("a"))["a"] == listOf("9.9.9.9"), "a cached domain can still be refreshed at the bound")

        // failure memory: a failed domain is not asked again for a while
        var now = 0L
        val timed = ProxyIpResolveCache(failureTtlMs = 1_000L, clock = { now })
        check(timed.lookupFailed(stamp, listOf("a")).isEmpty(), "nothing failed before anything is stored")
        timed.storeFailed(stamp, listOf("a", "b"))
        check(timed.lookupFailed(stamp, listOf("a", "c")) == setOf("a"), "only wanted failed domains return")
        now = 999L
        check(timed.lookupFailed(stamp, listOf("a")) == setOf("a"), "a failure is remembered until the time is up")
        now = 1_000L
        check(timed.lookupFailed(stamp, listOf("a", "b")).isEmpty(), "an expired failure is asked again")
        timed.storeFailed(stamp, listOf("a"))
        timed.store(stamp, mapOf("a" to listOf("1.1.1.1")))
        check(timed.lookupFailed(stamp, listOf("a")).isEmpty() && timed.lookup(stamp, listOf("a")).size == 1, "a domain that resolved later is no longer failed")
        timed.storeFailed(stamp, listOf("a"))
        check(timed.lookupFailed(stamp, listOf("a")).isEmpty(), "a domain with cached IPs is never marked failed")
        timed.storeFailed(stamp, listOf("z"))
        check(timed.lookupFailed(stamp.copy(modified = 5L), listOf("z")).isEmpty(), "a changed source stamp drops the failure memory")
        timed.storeFailed(stamp, listOf("z"))
        timed.clear("src")
        check(timed.lookupFailed(stamp, listOf("z")).isEmpty(), "clear also forgets failures (manual preview / apply asks again)")
        val smallFail = ProxyIpResolveCache(maxDomainsPerSource = 2, failureTtlMs = 1_000L, clock = { now })
        smallFail.storeFailed(stamp, listOf("a", "b", "c"))
        check(smallFail.lookupFailed(stamp, listOf("a", "b", "c")).size == 2, "failure memory is bounded per source")
    }
}
