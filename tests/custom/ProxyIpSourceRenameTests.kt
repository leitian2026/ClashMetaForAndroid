package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpSourceRename
import com.github.kr328.clash.common.custom.ProxyIpSourceRule

object ProxyIpSourceRenameTests {
    fun run() {
        everyNodeReferenceIsRenamed()
        oldNameStillDefinedIsIgnored()
        missingNewNameIsIgnored()
        renameChainsAreMerged()
        existingNewEntriesWin()
        hostsLastWrittenCountryKeysArePreserved()
        serverKeysAreRenamed()
        noChangeReturnsNull()
    }

    private fun everyNodeReferenceIsRenamed() {
        val rule = baseRule().copy(
            nodeCountries = mapOf("OldNode" to setOf("US")),
            serverNodeNames = listOf("OldNode"),
            serverNodeCountries = mapOf("OldNode" to "JP"),
            originalServers = mapOf("OldNode" to "old.example"),
            lastWrittenIps = mapOf("OldNode" to listOf("1.1.1.1")),
            lastBackupNodes = mapOf("OldNode" to "JP"),
            mode = ProxyIpSourceRule.Mode.Server,
        )
        val result = ProxyIpSourceRename.apply(rule, listOf("OldNode" to "NewNode"), setOf("NewNode"))
        check(result?.nodeCountries?.get("NewNode") == setOf("US"), "nodeCountries key is renamed")
        check(result?.serverNodeNames == listOf("NewNode"), "serverNodeNames item is renamed")
        check(result?.serverNodeCountries?.get("NewNode") == "JP", "serverNodeCountries key is renamed")
        check(result?.originalServers?.get("NewNode") == "old.example", "originalServers key is renamed")
        check(result?.lastWrittenIps?.get("NewNode") == listOf("1.1.1.1"), "server lastWrittenIps key is renamed")
        check(result?.lastBackupNodes == mapOf("NewNode" to "JP"), "server lastBackupNodes key is renamed")

        val hostsRule = baseRule().copy(hostsAutoTarget = true, hostsDomain = "OldNode")
        val hostsResult = ProxyIpSourceRename.apply(hostsRule, listOf("OldNode" to "NewNode"), setOf("NewNode"))
        check(hostsResult?.hostsDomain == "NewNode", "automatic hosts domain node name is renamed")
    }

    private fun oldNameStillDefinedIsIgnored() {
        val rule = baseRule().copy(nodeCountries = mapOf("OldNode" to setOf("US")))
        check(
            ProxyIpSourceRename.apply(rule, listOf("OldNode" to "NewNode"), setOf("OldNode", "NewNode")) == null,
            "rename is ignored while old name remains defined",
        )
    }

    private fun missingNewNameIsIgnored() {
        val rule = baseRule().copy(nodeCountries = mapOf("OldNode" to setOf("US")))
        check(
            ProxyIpSourceRename.apply(rule, listOf("OldNode" to "NewNode"), emptySet()) == null,
            "rename is ignored when new name is not defined",
        )
    }

    private fun renameChainsAreMerged() {
        val rule = baseRule().copy(nodeCountries = mapOf("A" to setOf("US"), "B" to setOf("JP")))
        val result = ProxyIpSourceRename.apply(rule, listOf("A" to "B", "B" to "C"), setOf("C"))
        check(result?.nodeCountries?.get("C") == setOf("JP"), "chain keeps final-name entry when both names collapse")
    }

    private fun existingNewEntriesWin() {
        val rule = baseRule().copy(
            nodeCountries = linkedMapOf("OldNode" to setOf("US"), "NewNode" to setOf("JP")),
            serverNodeCountries = linkedMapOf("OldNode" to "US", "NewNode" to "JP"),
            originalServers = linkedMapOf("OldNode" to "old.example", "NewNode" to "new.example"),
        )
        val result = ProxyIpSourceRename.apply(rule, listOf("OldNode" to "NewNode"), setOf("NewNode"))
        check(result?.nodeCountries == mapOf("NewNode" to setOf("JP")), "existing nodeCountries entry wins collision")
        check(result?.serverNodeCountries == mapOf("NewNode" to "JP"), "existing serverNodeCountries entry wins collision")
        check(result?.originalServers == mapOf("NewNode" to "new.example"), "existing originalServers entry wins collision")
    }

    private fun hostsLastWrittenCountryKeysArePreserved() {
        val rule = baseRule().copy(
            mode = ProxyIpSourceRule.Mode.Hosts,
            lastWrittenIps = mapOf("US" to listOf("1.1.1.1")),
        )
        val result = ProxyIpSourceRename.apply(rule, listOf("US" to "NewName"), setOf("NewName"))
        check(result == null, "hosts lastWrittenIps country key is not treated as a node name")
    }

    private fun serverKeysAreRenamed() {
        val rule = baseRule().copy(
            mode = ProxyIpSourceRule.Mode.Server,
            lastWrittenIps = mapOf("OldNode" to listOf("1.1.1.1")),
            originalServers = mapOf("OldNode" to "old.example"),
        )
        val result = ProxyIpSourceRename.apply(rule, listOf("OldNode" to "NewNode"), setOf("NewNode"))
        check(result?.lastWrittenIps?.containsKey("NewNode") == true, "server lastWrittenIps key is renamed")
        check(result?.originalServers?.containsKey("NewNode") == true, "server originalServers key is renamed")
    }

    private fun noChangeReturnsNull() {
        check(ProxyIpSourceRename.apply(baseRule(), listOf("OldNode" to "NewNode"), emptySet()) == null, "no changes returns null")
    }

    private fun baseRule() = ProxyIpSourceRule(
        sourceUuid = "source-rename-test",
        targetUuid = "target-rename-test",
        mode = ProxyIpSourceRule.Mode.Hosts,
    )
}
