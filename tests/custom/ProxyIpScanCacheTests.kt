package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.service.custom.ProxyIpScanCache
import java.io.File

object ProxyIpScanCacheTests { // #180
    fun run() {
        val dir = File(System.getProperty("java.io.tmpdir"), "cmfa-scan-cache-" + System.nanoTime()).apply { mkdirs() }
        try {
            val file = File(dir, "config.yaml")
            file.writeText("proxies:\n  - name: US-1\n    server: 1.1.1.1\n    port: 443\n", Charsets.UTF_8)
            var reads = 0
            val reader: (File) -> String? = { reads++; it.readText(Charsets.UTF_8) }
            val cache = ProxyIpScanCache()

            val first = cache.get(file, reader)
            check(first != null && first.scan.nodes.size == 1, "file is scanned")
            check(cache.get(file, reader) === first && reads == 1, "unchanged file is not read or scanned again")
            check(first!!.matches.size == first.scan.nodes.size, "country matches follow the node list")

            file.writeText("proxies:\n  - name: US-1\n    server: 1.1.1.1\n    port: 443\n  - name: JP-1\n    server: 2.2.2.2\n    port: 443\n", Charsets.UTF_8)
            val second = cache.get(file, reader)
            check(second !== first && second?.scan?.nodes?.size == 2 && reads == 2, "changed length gives a fresh scan")

            file.setLastModified(file.lastModified() + 5000L)
            check(cache.get(file, reader) !== second && reads == 3, "changed modified time gives a fresh scan")

            check(cache.get(File(dir, "missing.yaml")) { null } == null, "unreadable file gives null")
            cache.clear()
            val afterClear = reads
            cache.get(file, reader)
            check(reads == afterClear + 1, "clear forces a new read")

            val seedCache = ProxyIpScanCache()
            val seedText = "proxies:\n  - name: a\n    server: 3.3.3.3\n"
            val seedFile = File(dir, "seed.yaml").apply { writeText(seedText, Charsets.UTF_8) }
            val seeded = seedCache.getForText(seedFile, seedText, reader)
            check(seeded.scan.nodes.size == 1, "committed update text is scanned")
            val beforeSeed = reads
            check(seedCache.get(seedFile, reader) === seeded && reads == beforeSeed, "a later read reuses the scan of the committed text")
            val mismatchFile = File(dir, "mismatch.yaml").apply { writeText("proxies:\n  - name: x\n    server: 4.4.4.4\n", Charsets.UTF_8) }
            val given = seedCache.getForText(mismatchFile, "proxies:\n  - name: y\n    server: 5.5.5.5\n", reader)
            check(given.scan.nodes.firstOrNull()?.name == "y", "the scan is of the given text")
            val beforeMismatch = reads
            val viaFile = seedCache.get(mismatchFile, reader)
            check(reads == beforeMismatch + 1 && viaFile?.scan?.nodes?.firstOrNull()?.name == "x", "text that differs from the file is not cached for it")

            val small = ProxyIpScanCache(maxEntries = 1)
            val other = File(dir, "other.yaml").apply { writeText("proxies:\n  - name: a\n    server: 3.3.3.3\n", Charsets.UTF_8) }
            val before = reads
            small.get(file, reader)
            small.get(other, reader)
            small.get(file, reader)
            check(reads == before + 3, "entry count is bounded")
        } finally {
            dir.deleteRecursively()
        }
    }
}
