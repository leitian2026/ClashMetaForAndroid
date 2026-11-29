package com.github.kr328.clash.custom

import com.github.kr328.clash.BaseActivity
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyIpSourceStore
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.custom.ProxyIpSourceDesign
import com.github.kr328.clash.service.custom.ConfigUpdateSnapshot
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

/** CUSTOM #180: configure one subscription source for one local file profile. */
class ProxyIpSourceActivity : BaseActivity<ProxyIpSourceDesign>() {
    override suspend fun main() {
        val all = withProfile { queryAll() }
        val sources = all.filter { it.imported && !it.pending && it.type != Profile.Type.File }
        val targets = all.filter { it.imported && !it.pending && it.type == Profile.Type.File }
        val page = ProxyIpSourceDesign(this, sources, targets)
        setContentDesign(page)

        while (isActive) {
            select<Unit> {
                events.onReceive {
                    if (it == Event.ServiceRecreated) finish()
                }
                page.requests.onReceive { request ->
                    when (request) {
                        is ProxyIpSourceDesign.Request.SelectSource -> {
                            page.showSource(request.profile, scan(request.profile))
                        }
                        is ProxyIpSourceDesign.Request.SelectTarget -> {
                            val rule = withContext(Dispatchers.IO) {
                                ProxyIpSourceStore.read(this@ProxyIpSourceActivity, request.profile.uuid)
                            }
                            val savedSource = rule?.let { saved ->
                                sources.firstOrNull { it.uuid.toString() == saved.sourceUuid }
                            }
                            if (savedSource != null) page.showSource(savedSource, scan(savedSource))
                            page.showTarget(request.profile, scan(request.profile), rule)
                        }
                        is ProxyIpSourceDesign.Request.Save -> {
                            val saved = withContext(Dispatchers.IO) {
                                ProxyIpSourceStore.write(this@ProxyIpSourceActivity, request.rule)
                            }
                            if (saved) page.showSaved(request.rule) else page.showSaveFailed()
                        }
                    }
                }
            }
        }
    }

    private suspend fun scan(profile: Profile): ProxyServerScanner.Result? = withContext(Dispatchers.IO) {
        val file = importedDir.resolve(profile.uuid.toString()).resolve("config.yaml")
        if (!file.isFile || file.length() <= 0L || file.length() > ConfigUpdateSnapshot.MAX_BYTES) return@withContext null
        try {
            ProxyServerScanner.scan(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}
