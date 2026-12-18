package com.github.kr328.clash.service

import android.content.Context
import android.net.Uri
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.common.custom.CarrierSwitchStore // CUSTOM (CUSTOM.md #169)
import com.github.kr328.clash.common.custom.UpdateGuardStore // CUSTOM:
import com.github.kr328.clash.common.custom.ProxyIpSourceStore // CUSTOM #180
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.service.data.Imported
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.data.Pending
import com.github.kr328.clash.service.data.PendingDao
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.custom.ConfigErrorText
import com.github.kr328.clash.service.custom.ConfigHistory
import com.github.kr328.clash.service.custom.ConfigUpdateSnapshot // CUSTOM (CUSTOM.md #170)
import com.github.kr328.clash.service.custom.UpdateGuard // CUSTOM:
import com.github.kr328.clash.service.custom.ProxyIpSourceApplier // CUSTOM #180
import com.github.kr328.clash.service.custom.ProxyIpSourceRerun // CUSTOM #180
import com.github.kr328.clash.service.remote.IFetchObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.pendingDir
import com.github.kr328.clash.service.util.processingDir
import com.github.kr328.clash.service.util.sendProfileChanged
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.*
import java.util.concurrent.TimeUnit

object ProfileProcessor {
    private val profileLock = Mutex()
    private val processLock = Mutex()

    suspend fun apply(
        context: Context,
        uuid: UUID,
        callback: IFetchObserver? = null,
        keepHistory: Boolean = true, // CUSTOM #180: automatic IP rewrites keep no history version
        fetchSubscription: Boolean = true, // CUSTOM #183: profile properties save validates the cached config without fetching the subscription
        beforeApply: (suspend () -> Unit)? = null, // CUSTOM #180: runs under the same locks, may throw to skip
    ) {
        withContext(NonCancellable) {
            processLock.withLock {
                beforeApply?.let { profileLock.withLock { it() } } // CUSTOM #180
                val snapshot = profileLock.withLock {
                    val pending =
                        PendingDao().queryByUUID(uuid) ?: throw IllegalArgumentException("profile $uuid not found")

                    pending.enforceFieldValid()

                    context.processingDir.deleteRecursively()
                    context.processingDir.mkdirs()

                    context.pendingDir.resolve(pending.uuid.toString())
                        .copyRecursively(context.processingDir, overwrite = true)

                    pending
                }

                Clash.setAgeSecretKey(snapshot.ageSecretKey?.takeIf { it.isNotBlank() })

                val force = (fetchSubscription || !ImportedDao().exists(snapshot.uuid)) && snapshot.type != Profile.Type.File // CUSTOM #183: a new profile has only an empty config.yaml, so it must still be fetched
                val subscriptionInfo = try {
                    fetchProfile(context, snapshot.source, force, callback)
                } catch (e: Exception) {
                    // CUSTOM (CUSTOM.md #27): say which line of config.yaml the core refused
                    throw ConfigErrorText.explain(context, context.processingDir, e)
                }

                var replaced = false
                profileLock.withLock {
                    if (PendingDao().queryByUUID(snapshot.uuid) == snapshot) {
                        if (snapshot.type == Profile.Type.File) { if (keepHistory) ConfigHistory.keep(context, snapshot.uuid) } // CUSTOM (CUSTOM.md #28 #56, #180 keepHistory): keep the version being replaced and the new one (only self-edited profiles have a history)
                        else ConfigUpdateSnapshot.keep(context, snapshot.uuid) // CUSTOM (CUSTOM.md #170): one previous subscription config
                        context.importedDir.resolve(snapshot.uuid.toString()).deleteRecursively()
                        context.processingDir.copyRecursively(context.importedDir.resolve(snapshot.uuid.toString()))

                        val old = ImportedDao().queryByUUID(snapshot.uuid)
                        // CUSTOM: Auto-update disabled by default; ignore subscription-provided interval on first import.
                        val updateInterval = snapshot.interval
                        val new = Imported(
                            snapshot.uuid,
                            snapshot.name,
                            snapshot.type,
                            snapshot.source,
                            updateInterval,
                            subscriptionInfo?.subUpload ?: 0,
                            subscriptionInfo?.subDownload ?: 0,
                            subscriptionInfo?.subTotal ?: 0,
                            subscriptionInfo?.subExpire ?: 0,
                            old?.createdAt ?: System.currentTimeMillis(),
                            ageSecretKey = snapshot.ageSecretKey
                        )
                        if (old != null) {
                            ImportedDao().update(new)
                        } else {
                            ImportedDao().insert(new)
                        }

                        PendingDao().remove(snapshot.uuid)
                        ProxyIpSourceRerun.onTargetReleasedAsync(context, snapshot.uuid) // CUSTOM #180: edited target saved, retry skipped run

                        context.pendingDir.resolve(snapshot.uuid.toString()).deleteRecursively()

                        replaced = true
                        context.sendProfileChanged(snapshot.uuid)
                    }
                }
                if (replaced && snapshot.type != Profile.Type.File) {
                    UpdateGuard.afterUpdateAsync(context, snapshot.uuid) // CUSTOM:
                    ProxyIpSourceApplier.afterUpdateAsync(context, snapshot.uuid) {
                        context.importedDir.resolve(snapshot.uuid.toString()).resolve("config.yaml")
                            .takeIf { it.isFile && it.length() in 1L..ConfigUpdateSnapshot.MAX_BYTES }
                            ?.let { file -> runCatching { file.readText(Charsets.UTF_8) }.getOrNull() }
                    } // CUSTOM #180: defer reading until enabled/rules checks pass
                }
            }
        }
    }

    suspend fun update(context: Context, uuid: UUID, callback: IFetchObserver?) {
        withContext(NonCancellable) {
            processLock.withLock {
                val snapshot = profileLock.withLock {
                    val imported =
                        ImportedDao().queryByUUID(uuid) ?: throw IllegalArgumentException("profile $uuid not found")

                    context.processingDir.deleteRecursively()
                    context.processingDir.mkdirs()

                    context.importedDir.resolve(imported.uuid.toString())
                        .copyRecursively(context.processingDir, overwrite = true)

                    imported
                }

                Clash.setAgeSecretKey(snapshot.ageSecretKey?.takeIf { it.isNotBlank() })

                val subscriptionInfo = fetchProfile(context, snapshot.source, true, callback)

                var replaced = false
                profileLock.withLock {
                    val imported = ImportedDao().queryByUUID(snapshot.uuid)
                    if (imported != null) {
                        if (snapshot.type != Profile.Type.File) ConfigUpdateSnapshot.keep(context, snapshot.uuid) // CUSTOM (CUSTOM.md #170)
                        context.importedDir.resolve(snapshot.uuid.toString()).deleteRecursively()
                        context.processingDir.copyRecursively(context.importedDir.resolve(snapshot.uuid.toString()))

                        val upload = subscriptionInfo?.subUpload
                        if (upload != null) {
                            ImportedDao().update(
                                imported.copy(
                                    upload = upload,
                                    download = subscriptionInfo.subDownload ?: 0,
                                    total = subscriptionInfo.subTotal ?: 0,
                                    expire = subscriptionInfo.subExpire ?: 0,
                                )
                            )
                        }

                        replaced = true
                        context.sendProfileChanged(snapshot.uuid)
                    }
                }
                if (replaced && snapshot.type != Profile.Type.File) {
                    UpdateGuard.afterUpdateAsync(context, snapshot.uuid) // CUSTOM:
                    ProxyIpSourceApplier.afterUpdateAsync(context, snapshot.uuid) {
                        context.importedDir.resolve(snapshot.uuid.toString()).resolve("config.yaml")
                            .takeIf { it.isFile && it.length() in 1L..ConfigUpdateSnapshot.MAX_BYTES }
                            ?.let { file -> runCatching { file.readText(Charsets.UTF_8) }.getOrNull() }
                    } // CUSTOM #180: defer reading until enabled/rules checks pass
                }
            }
        }
    }

    private suspend fun fetchProfile(
        context: Context,
        source: String,
        force: Boolean,
        callback: IFetchObserver?,
    ): FetchStatus? {
        var subscriptionInfo: FetchStatus? = null
        var cb = callback

        Clash.fetchAndValid(context.processingDir, source, force) {
            if (it.action == FetchStatus.Action.SubscriptionInfo) {
                subscriptionInfo = it
                return@fetchAndValid
            }

            try {
                cb?.updateStatus(it)
            } catch (e: Exception) {
                cb = null

                Log.w("Report fetch status: $e", e)
            }
        }.await()

        return subscriptionInfo
    }

    suspend fun delete(context: Context, uuid: UUID) {
        withContext(NonCancellable) {
            profileLock.withLock {
                ImportedDao().remove(uuid)
                PendingDao().remove(uuid)

                val pending = context.pendingDir.resolve(uuid.toString())
                val imported = context.importedDir.resolve(uuid.toString())

                pending.deleteRecursively()
                imported.deleteRecursively()
                ConfigHistory.deleteAll(context, uuid) // CUSTOM (CUSTOM.md #56): its history goes with it
                ConfigUpdateSnapshot.deleteAll(context, uuid) // CUSTOM (CUSTOM.md #170)
                CarrierSwitchStore.delete(context, uuid) // CUSTOM (CUSTOM.md #169): its carrier mapping goes with it
                UpdateGuardStore.delete(context, uuid) // CUSTOM:: its warning goes with it
                ProxyIpSourceStore.delete(context, uuid) // CUSTOM #180: target rule goes with it
                ProxyIpSourceStore.deleteBySource(context, uuid) // CUSTOM #180: source rules go with it

                context.sendProfileChanged(uuid)
            }
        }
    }

    suspend fun release(context: Context, uuid: UUID): Boolean {
        return withContext(NonCancellable) {
            profileLock.withLock {
                PendingDao().remove(uuid)

                val released = context.pendingDir.resolve(uuid.toString()).deleteRecursively()
                ProxyIpSourceRerun.onTargetReleasedAsync(context, uuid) // CUSTOM #180: event-triggered target retry
                released
            }
        }
    }

    suspend fun active(context: Context, uuid: UUID) {
        withContext(NonCancellable) {
            profileLock.withLock {
                if (ImportedDao().exists(uuid)) {
                    val store = ServiceStore(context)

                    store.activeProfile = uuid

                    context.sendProfileChanged(uuid)
                }
            }
        }
    }

    private fun Pending.enforceFieldValid() {
        val scheme = Uri.parse(source)?.scheme?.lowercase(Locale.getDefault())

        when {
            name.isBlank() -> throw IllegalArgumentException("Empty name")

            source.isEmpty() && type != Profile.Type.File -> throw IllegalArgumentException("Invalid url")

            source.isNotEmpty() && scheme != "https" && scheme != "http" && scheme != "content" -> throw IllegalArgumentException(
                "Unsupported url $source"
            )

            interval != 0L && TimeUnit.MILLISECONDS.toMinutes(interval) < 15 -> throw IllegalArgumentException("Invalid interval")
        }
    }

}
