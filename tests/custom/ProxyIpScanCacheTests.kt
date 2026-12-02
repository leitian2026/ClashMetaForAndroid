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
