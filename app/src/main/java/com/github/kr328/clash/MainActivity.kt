package com.github.kr328.clash

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.common.util.ticker
import com.github.kr328.clash.custom.ConnectionsActivity
import com.github.kr328.clash.custom.ConfigCheckActivity // CUSTOM: CUSTOM.md #22
import com.github.kr328.clash.custom.ErrorsActivity // CUSTOM: CUSTOM.md #21
import com.github.kr328.clash.custom.MuxActivity
import com.github.kr328.clash.custom.ProxyIpSourceRemote // CUSTOM: changes.md #180
import com.github.kr328.clash.custom.customNodeIpEvents
import com.github.kr328.clash.custom.refreshCustom
import com.github.kr328.clash.custom.refreshIssues
import com.github.kr328.clash.custom.resetGroupTestWarning
import com.github.kr328.clash.custom.retryFailedNetworkIdentity // CUSTOM: changes.md #168
import com.github.kr328.clash.design.MainDesign
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import com.github.kr328.clash.core.bridge.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import com.github.kr328.clash.design.R as DesignR

class MainActivity : BaseActivity<MainDesign>() {
    override suspend fun main() {
        val design = MainDesign(this)

        setContentDesign(design)

        // CUSTOM: changes.md #180 — read the persisted master switch once before showing the card.
        design.setProxyIpEnabled(ProxyIpSourceRemote.getEnabled(this@MainActivity) ?: true)
        design.fetch()

        val ticker = ticker(TimeUnit.SECONDS.toMillis(1))
        val customNodeIp = customNodeIpEvents() // CUSTOM: CUSTOM.md #7

        while (isActive) {
            select<Unit> {
                events.onReceive {
                    if (it == Event.ActivityStart) retryFailedNetworkIdentity() // CUSTOM: changes.md #168
                    when (it) {
                        Event.ActivityStart,
                        Event.ServiceRecreated,
                        Event.ClashStop, Event.ClashStart,
                        Event.ProfileLoaded, Event.ProfileChanged -> design.fetch()
                        else -> Unit
                    }
                }
                design.requests.onReceive {
                    when (it) {
                        MainDesign.Request.ToggleStatus -> {
                            if (clashRunning)
                                stopClashService()
                            else
                                design.startClash()
                        }
                        MainDesign.Request.OpenProxy ->
                            startActivity(ProxyActivity::class.intent)
                        MainDesign.Request.OpenProfiles ->
                            startActivity(ProfilesActivity::class.intent)
                        MainDesign.Request.OpenProviders ->
                            startActivity(ProvidersActivity::class.intent)
                        MainDesign.Request.OpenLogs -> {
                            if (LogcatService.running) {
                                startActivity(LogcatActivity::class.intent)
                            } else {
                                startActivity(LogsActivity::class.intent)
                            }
                        }
                        MainDesign.Request.OpenConnections -> // CUSTOM: CUSTOM.md #8
                            startActivity(ConnectionsActivity::class.intent)
                        MainDesign.Request.OpenMux -> // CUSTOM: CUSTOM.md #20
                            startActivity(MuxActivity::class.intent)
                        MainDesign.Request.OpenErrors -> // CUSTOM: CUSTOM.md #21
                            startActivity(ErrorsActivity::class.intent)
                        MainDesign.Request.OpenConfigCheck -> // CUSTOM: CUSTOM.md #22
                            startActivity(ConfigCheckActivity::class.intent)
                        MainDesign.Request.SetProxyIpEnabled -> { // CUSTOM: changes.md #180
                            val enabled = design.consumeRequestedProxyIpEnabled()
                            if (enabled != null) {
                                val confirmed = ProxyIpSourceRemote.setEnabled(this@MainActivity, enabled)
                                design.setProxyIpEnabled(confirmed ?: !enabled)
                            }
                        }
                        MainDesign.Request.ResetGroupTestWarning -> // CUSTOM: changes.md #185
                            design.resetGroupTestWarning()
                        MainDesign.Request.OpenSettings ->
                            startActivity(SettingsActivity::class.intent)
                        MainDesign.Request.OpenHelp ->
                            startActivity(HelpActivity::class.intent)
                        MainDesign.Request.OpenAbout ->
                            design.showAbout(queryAppVersionName())
                    }
                }
                customNodeIp.onReceive { // CUSTOM: CUSTOM.md #7
                    design.refreshCustom(clashRunning)
                }
                if (clashRunning && activityStarted) { // CUSTOM: CUSTOM.md #35 (activityStarted: nothing while the page is in the background)
                    ticker.onReceive {
                        design.fetchTraffic()
                        design.tickUptime() // CUSTOM: changes.md #174
                    }
                }
            }
        }
    }

    private suspend fun MainDesign.fetch() {
        setClashRunning(clashRunning)
        // CUSTOM: changes.md #174 (one provider call per fetch, off the main thread)
        setUptimeStart(
            if (clashRunning) withContext(Dispatchers.IO) { com.github.kr328.clash.custom.ServiceUptime.startedAt(this@MainActivity) } else -1L
        )

        val state = withClash {
            queryTunnelState()
        }
        val providers = withClash {
            queryProviders()
        }

        setMode(state.mode)
        setHasProviders(providers.isNotEmpty())
        setCustomCards(clashRunning, state) // CUSTOM: CUSTOM.md #6, #7
        refreshIssues(clashRunning) // CUSTOM: CUSTOM.md #53

        withProfile {
            setProfileName(queryActive()?.name)
        }
    }

    private suspend fun MainDesign.fetchTraffic() {
        withClash {
            setForwarded(queryTrafficTotal())
        }
    }

    private suspend fun MainDesign.startClash() {
        val active = withProfile { queryActive() }

        if (active == null || !active.imported) {
            showToast(DesignR.string.no_profile_selected, ToastDuration.Long) {
                setAction(DesignR.string.profiles) {
                    startActivity(ProfilesActivity::class.intent)
                }
            }

            return
        }

        val vpnRequest = startClashService()

        try {
            if (vpnRequest != null) {
                val result = startActivityForResult(
                    ActivityResultContracts.StartActivityForResult(),
                    vpnRequest
                )

                if (result.resultCode == RESULT_OK)
                    startClashService()
            }
        } catch (e: Exception) {
            design?.showToast(DesignR.string.unable_to_start_vpn, ToastDuration.Long)
        }
    }

    private suspend fun queryAppVersionName(): String {
        return withContext(Dispatchers.IO) {
            packageManager.getPackageInfo(packageName, 0).versionName + "\n" + Bridge.nativeCoreVersion().replace("_", "-")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val requestPermissionLauncher =
                registerForActivityResult(RequestPermission()
                ) { isGranted: Boolean ->
                }
            if (ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setupShortcuts()
    }

    private fun setupShortcuts() {
        // Skip dynamic shortcut setup when the app icon is hidden.
        if (uiStore.hideAppIcon) return

        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
            Intent.FLAG_ACTIVITY_NO_ANIMATION

        val toggle = ShortcutInfoCompat.Builder(this, "toggle_clash")
            .setShortLabel(getString(DesignR.string.shortcut_toggle_short))
            .setLongLabel(getString(DesignR.string.shortcut_toggle_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_all))
            .setIntent(
                Intent(Intents.ACTION_TOGGLE_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(0)
            .build()

        val start = ShortcutInfoCompat.Builder(this, "start_clash")
            .setShortLabel(getString(DesignR.string.shortcut_start_short))
            .setLongLabel(getString(DesignR.string.shortcut_start_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_on))
            .setIntent(
                Intent(Intents.ACTION_START_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(1)
            .build()

        val stop = ShortcutInfoCompat.Builder(this, "stop_clash")
            .setShortLabel(getString(DesignR.string.shortcut_stop_short))
            .setLongLabel(getString(DesignR.string.shortcut_stop_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_off))
            .setIntent(
                Intent(Intents.ACTION_STOP_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(2)
            .build()

        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(toggle, start, stop))
    }
}
