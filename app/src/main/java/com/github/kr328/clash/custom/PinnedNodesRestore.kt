package com.github.kr328.clash.custom

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// CUSTOM (CUSTOM.md #188): pin files are named by profile UUID; after a restore move them to the new UUID.
internal object PinnedNodesRestore {
    suspend fun remap(
        context: Context,
        backup: BackupManager.Backup,
        uuidMap: Map<String, UUID>,
        failed: MutableList<String>,
    ) = withContext(Dispatchers.IO) {
        val targets = uuidMap.values.mapTo(HashSet()) { it.toString() }
        val dir = context.filesDir.resolve("custom/pinned_nodes")

        uuidMap.forEach { (old, new) ->
            val source = File(backup.root, "extra/custom/pinned_nodes/$old.json")
            if (old == new.toString() || !source.isFile) return@forEach

            runCatching {
                source.copyTo(dir.resolve("$new.json"), overwrite = true)
                if (old !in targets) dir.resolve("$old.json").delete()
            }.onFailure { failed.add("固定节点 $old") }
        }
    }
}
