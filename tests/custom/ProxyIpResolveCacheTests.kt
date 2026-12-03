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
        // failure wait grows: 1x, 3x, then 12x the base wait; a success or clear starts again
        now = 0L
        val grow = ProxyIpResolveCache(failureTtlMs = 1_000L, clock = { now })
        grow.storeFailed(stamp, listOf("g"))
        now = 999L
        check(grow.lookupFailed(stamp, listOf("g")) == setOf("g"), "first failure waits the base time")
        now = 1_000L
        check(grow.lookupFailed(stamp, listOf("g")).isEmpty(), "first wait is over after the base time")
        grow.storeFailed(stamp, listOf("g"))
        now = 1_000L + 2_999L
        check(grow.lookupFailed(stamp, listOf("g")) == setOf("g"), "second failure waits 3 times as long")
        now = 1_000L + 3_000L
        check(grow.lookupFailed(stamp, listOf("g")).isEmpty(), "second wait is over after 3 times the base time")
        grow.storeFailed(stamp, listOf("g"))
        now = 4_000L + 11_999L
        check(grow.lookupFailed(stamp, listOf("g")) == setOf("g"), "third failure waits 12 times as long")
        now = 4_000L + 12_000L
        grow.storeFailed(stamp, listOf("g"))
        now = 16_000L + 11_999L
        check(grow.lookupFailed(stamp, listOf("g")) == setOf("g"), "the wait stops growing at 12 times the base time")
        now = 16_000L + 12_000L
        check(grow.lookupFailed(stamp, listOf("g")).isEmpty(), "the longest wait ends too")
        grow.store(stamp, mapOf("g" to listOf("7.7.7.7")))
        grow.clear("src")
        grow.storeFailed(stamp, listOf("g"))
        now += 999L
        check(grow.lookupFailed(stamp, listOf("g")) == setOf("g"), "after a success the wait starts at the base time again")
        now += 1L
        check(grow.lookupFailed(stamp, listOf("g")).isEmpty(), "and ends after it")
        grow.storeFailed(stamp, listOf("h"), escalate = false)
        now += 100L
        grow.storeFailed(stamp, listOf("h"), escalate = false)
        now += 100L
        grow.storeFailed(stamp, listOf("h"), escalate = false)
        now += 999L
        check(grow.lookupFailed(stamp, listOf("h")) == setOf("h"), "a failed query (escalate = false) keeps the base wait")
        now += 1L
        check(grow.lookupFailed(stamp, listOf("h")).isEmpty(), "a failed query never makes the wait longer")
        grow.storeFailed(stamp, listOf("h"))
        grow.clearFailures()
        check(grow.lookupFailed(stamp, listOf("h")).isEmpty(), "clearFailures forgets every failure (the network changed)")
        grow.store(stamp, mapOf("k" to listOf("8.8.4.4")))
        grow.clearFailures()
        check(grow.lookup(stamp, listOf("k")).size == 1, "clearFailures keeps resolved IPs")

        // subscription update with an unchanged node list keeps the IPs for 12 hours at most
        var wall = 1_000L
        val kept = ProxyIpResolveCache(wallClock = { wall })
        val s1 = ProxyIpResolveCache.Stamp("u", 10L, 100L)
        val s2 = ProxyIpResolveCache.Stamp("u", 20L, 120L)
        check(!kept.onSourceUpdated(s1, "fp1"), "nothing to keep for a source seen the first time")
        kept.store(s1, mapOf("a.example" to listOf("1.1.1.1")))
        check(kept.onSourceUpdated(s2, "fp1"), "the same node list keeps the entry")
        check(kept.lookup(s2, listOf("a.example")).size == 1, "the kept entry answers for the new file stamp")
        wall += ProxyIpResolveCache.UPDATE_KEEP_MS - 1
        check(kept.onSourceUpdated(s1, "fp1"), "just under 12 hours after the IPs were resolved they are still kept")
        wall += 1
        check(!kept.onSourceUpdated(s2, "fp1"), "12 hours after the IPs were resolved an update drops them")
        check(kept.lookup(s2, listOf("a.example")).isEmpty(), "dropped IPs are gone")
        kept.store(s2, mapOf("a.example" to listOf("1.1.1.1")))
        check(!kept.onSourceUpdated(s1, "fp2"), "a changed node list drops the entry")
        check(kept.lookup(s1, listOf("a.example")).isEmpty(), "nothing is left after a changed node list")
        check(!kept.onSourceUpdated(s2, ""), "an empty fingerprint never keeps anything")

        // saved copy: young sources come back after a restart, failures do not
        wall = 5_000L
        val before = ProxyIpResolveCache(wallClock = { wall })
        before.onSourceUpdated(s1, "fpx")
        before.store(s1, mapOf("a.example" to listOf("1.1.1.1", "2.2.2.2")))
        before.storeFailed(s1, listOf("b.example"))
        val saved = before.exportSaved()
        check(saved.size == 1 && saved[0].fingerprint == "fpx" && saved[0].ips["a.example"] == listOf("1.1.1.1", "2.2.2.2"), "the export holds stamp, fingerprint and IPs")
        wall += ProxyIpResolveCache.UPDATE_KEEP_MS - 1
        val after = ProxyIpResolveCache(wallClock = { wall })
        after.importSaved(saved)
        check(after.lookup(s1, listOf("a.example", "b.example")).keys == setOf("a.example"), "restored IPs answer for the same stamp")
        check(after.lookupFailed(s1, listOf("b.example")).isEmpty(), "failures are not restored")
        check(after.onSourceUpdated(s2, "fpx"), "a restored entry is kept over an update of the same node list")
        wall += 1
        val old = ProxyIpResolveCache(wallClock = { wall })
        old.importSaved(saved)
        check(old.lookup(s1, listOf("a.example")).isEmpty(), "an entry 12 hours old is not restored")
        val busy = ProxyIpResolveCache(wallClock = { wall - 1 })
        busy.store(s1, mapOf("z.example" to listOf("9.9.9.9")))
        busy.importSaved(saved)
        check(busy.lookup(s1, listOf("z.example")).size == 1, "a restore never replaces an entry made in this process")
        val counter = ProxyIpResolveCache()
        val c0 = counter.changes
        counter.store(s1, mapOf("a" to listOf("1.1.1.1")))
        val c1 = counter.changes
        counter.store(s1, mapOf("a" to listOf("1.1.1.1")))
        check(c1 > c0 && counter.changes == c1, "storing the same IPs again is no change")
        check(!counter.clear("other") && counter.clear(s1.sourceKey) && counter.changes > c1, "clear reports whether an entry existed and counts as a change")

        val smallFail = ProxyIpResolveCache(maxDomainsPerSource = 2, failureTtlMs = 1_000L, clock = { now })
        smallFail.storeFailed(stamp, listOf("a", "b", "c"))
        check(smallFail.lookupFailed(stamp, listOf("a", "b", "c")).size == 2, "failure memory is bounded per source")
    }
}
