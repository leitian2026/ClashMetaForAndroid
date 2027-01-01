package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.trafficTotal
import com.github.kr328.clash.design.databinding.DesignAboutBinding
import com.github.kr328.clash.design.custom.MainCustomCards
import com.github.kr328.clash.design.custom.MainCustomMenu // CUSTOM: CUSTOM.md #32
import com.github.kr328.clash.design.custom.IssuesDisplayState
import com.github.kr328.clash.design.databinding.DesignMainBinding
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.design.util.root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainDesign(context: Context) : Design<MainDesign.Request>(context) {
    enum class Request {
        ToggleStatus,
        OpenProxy,
        OpenProfiles,
        OpenProviders,
        OpenLogs,
        OpenConnections, // CUSTOM: CUSTOM.md #8
        OpenMux, // CUSTOM: CUSTOM.md #20
        OpenErrors, // CUSTOM: CUSTOM.md #21
        OpenConfigCheck, // CUSTOM: CUSTOM.md #22
        SetProxyIpEnabled, // CUSTOM: changes.md #180
        ResetGroupTestWarning, // CUSTOM: changes.md #185
        OpenSettings,
        OpenHelp,
        OpenAbout,
    }

    private val binding = DesignMainBinding
        .inflate(context.layoutInflater, context.root, false)

    override val root: View
        get() = binding.root

    // CUSTOM: GeoSite reminder + current node IP on the proxy card, CUSTOM.md #6, #7
    private var requestedProxyIpEnabled: Boolean? = null
    private val customCards = MainCustomCards(context, binding.root) {
        requestedProxyIpEnabled = it
        requests.trySend(Request.SetProxyIpEnabled)
    }

    // CUSTOM: changes.md #35: reads the issues card's small files off the main thread and redraws it only when an input changed
    private val customIssuesFeed = com.github.kr328.clash.design.custom.MainIssuesFeed(context, customCards)

    // CUSTOM: top-right menu (cloud backup, local export / import), CUSTOM.md #32
    private val customMenu = MainCustomMenu(context, binding.root)

    // CUSTOM: changes.md #174: "running for ..." text after the running label
    private val customUptime = com.github.kr328.clash.design.custom.MainUptime(context)

    private val customAutoPick = com.github.kr328.clash.design.custom.MainAutoPickLine(context) // CUSTOM #185

    suspend fun setAutoPick(status: com.github.kr328.clash.design.custom.AutoPickStatus?) { // CUSTOM #185
        withContext(Dispatchers.Main) {
            binding.customTesting = customAutoPick.status(status)
        }
    }

    suspend fun setGroupTestOver(limit: Int, groups: String, stopped: String = "") { // CUSTOM #185: 0 = no warning
        withContext(Dispatchers.Main) {
            val over =
                if (limit > 0) context.getString(com.github.kr328.clash.design.R.string.custom_group_test_over, groups, limit) else null
            // CUSTOM #24: groups that no longer test after failures share the card
            val gaveUp =
                if (stopped.isNotEmpty()) context.getString(com.github.kr328.clash.design.R.string.custom_group_test_stopped, stopped) else null
            binding.groupTestOver = listOfNotNull(over, gaveUp).joinToString("\n").ifEmpty { null }
        }
    }

    suspend fun setUptimeStart(startedAt: Long) { // CUSTOM: changes.md #174
        withContext(Dispatchers.Main) {
            customUptime.setStart(startedAt)
            binding.uptime = customUptime.text()
        }
    }

    suspend fun tickUptime() { // CUSTOM: changes.md #174 (called by the existing 1 s ticker; rebuilds the text once a minute)
        customIssuesFeed.tickAge() // CUSTOM: changes.md #180 (once-a-minute age text of the country-IP line)
        customAutoPick.tick()?.let { withContext(Dispatchers.Main) { binding.customTesting = it } } // CUSTOM #185
        if (!customUptime.changed()) return
        withContext(Dispatchers.Main) {
            binding.uptime = customUptime.text()
        }
    }

    suspend fun setCustomCards(running: Boolean, state: TunnelState) {
        withContext(Dispatchers.Main) {
            binding.customIp = customCards.update(running, state)
        }
    }

    suspend fun setProxyIpEnabled(enabled: Boolean) { // CUSTOM: changes.md #180
        withContext(Dispatchers.Main) {
            customCards.setProxyIpEnabled(enabled)
        }
    }

    suspend fun setProxyIpTarget(target: Pair<String, String>?) { // CUSTOM: changes.md #180
        withContext(Dispatchers.Main) {
            customCards.setProxyIpTarget(target)
        }
    }

    fun consumeRequestedProxyIpEnabled(): Boolean? { // CUSTOM: changes.md #180
        val requested = requestedProxyIpEnabled
        requestedProxyIpEnabled = null
        return requested
    }

    // CUSTOM (CUSTOM.md #53, changes.md #35): the card for problems of the running config
    suspend fun refreshCustomIssues(running: Boolean, raw: String?, readFailed: String?): IssuesDisplayState =
        customIssuesFeed.refresh(running, raw, readFailed)

    suspend fun setProfileName(name: String?) {
        withContext(Dispatchers.Main) {
            binding.profileName = name
        }
    }

    suspend fun setClashRunning(running: Boolean) {
        withContext(Dispatchers.Main) {
            binding.clashRunning = running
        }
    }

    suspend fun setForwarded(value: Long) {
        withContext(Dispatchers.Main) {
            binding.forwarded = value.trafficTotal()
        }
    }

    suspend fun setMode(mode: TunnelState.Mode) {
        withContext(Dispatchers.Main) {
            binding.mode = when (mode) {
                TunnelState.Mode.Direct -> context.getString(R.string.direct_mode)
                TunnelState.Mode.Global -> context.getString(R.string.global_mode)
                TunnelState.Mode.Rule -> context.getString(R.string.rule_mode)
                else -> context.getString(R.string.rule_mode)
            }
        }
    }

    suspend fun setHasProviders(has: Boolean) {
        withContext(Dispatchers.Main) {
            binding.hasProviders = has
        }
    }

    suspend fun showAbout(versionName: String) {
        withContext(Dispatchers.Main) {
            val binding = DesignAboutBinding.inflate(context.layoutInflater).apply {
                this.versionName = versionName
            }

            AlertDialog.Builder(context)
                .setView(binding.root)
                .show()
        }
    }

    init {
        binding.self = this

        binding.colorClashStarted = context.resolveThemedColor(com.google.android.material.R.attr.colorPrimary)
        binding.colorClashStopped = context.resolveThemedColor(R.attr.colorClashStopped)
    }

    fun request(request: Request) {
        requests.trySend(request)
    }
}