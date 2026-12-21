package com.ks.streamflix.plugins.offline

import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.OfflineApi
import com.ks.streamflix.api.OfflineFile
import com.ks.streamflix.api.OfflineFileList
import com.ks.streamflix.api.OfflinePolicy
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.http.DevicePrincipal
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.http.visibleItem
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.DEVICE_AUTH
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import com.ks.streamflix.server.plugin.StoredData
import com.ks.streamflix.server.plugin.StoredSetting
import com.ks.streamflix.server.plugin.fileBytes
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

private const val FILE = "offline.json"

/**
 * Plugin `offline` (D73, specs/offline-downloads.md): each paired device's caps and expiry of offline
 * downloads, set by the administrator on the server computer; the check-in that renews them (an
 * unpaired device is refused it, and then deletes its downloads); and the exact sizes a device shows
 * before it downloads. The files themselves come from the core's stream route, under its access rules.
 */
class OfflinePlugin(private val clock: () -> Long = System::currentTimeMillis) : ServerPlugin {
    override val id = "offline"

    override fun storedData(dir: Path, secrets: com.ks.streamflix.secrets.ProtectedSecrets?) =
        StoredData(settings = listOf(StoredSetting(FILE) { fileBytes(dir.resolve(FILE)) }))

    override fun install(context: PluginContext) {
        val core = context.core
        val policies = OfflinePolicies(context.dataDir.resolve(FILE))
        core.auth.onDevicesRevoked { policies.forget(it) }
        context.addDevicePage("offline.device.link", OfflinePage.PATH)
        // Also away from home (phase 2, train D): the check-in and the sizes, nothing of the administrator's.
        context.openToRemote("GET ${OfflineApi.POLICY}", "GET ${OfflineApi.FILES}")
        val page = OfflinePage(core, context.strings, policies)
        context.routes {
            // The device alone: a check-in must work before anyone has chosen a profile.
            authenticate(DEVICE_AUTH) {
                get(OfflineApi.POLICY) { call.respond(checkIn(core, policies, call.principal<DevicePrincipal>()!!.deviceId)) }
            }
            authenticate(SESSION_AUTH) {
                get(OfflineApi.FILES) {
                    if (call.principal<SessionPrincipal>()!!.deviceId == null) throw DomainException("auth.error.signIn", DomainException.Kind.FORBIDDEN)
                    val ids = call.request.queryParameters["ids"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.distinct()
                    if (ids.isEmpty() || ids.size > OfflineApi.MAX_IDS) throw DomainException("common.error.notFound", DomainException.Kind.BAD_REQUEST)
                    val files = ids.map { id ->
                        val item = call.visibleItem(core, id)
                        // A photo's own file is never sent (specs/plan-songs-photos.md, SP6).
                        if (item.kind == ItemKind.PHOTO || item.kind == ItemKind.VIDEO || !item.available) throw DomainException("item.error.notFound", DomainException.Kind.NOT_FOUND)
                        val file = core.libraries.fileOf(id)
                        withContext(Dispatchers.IO) { OfflineFile(id, Files.size(file), Files.getLastModifiedTime(file).toMillis(), item.title, item.container) }
                    }
                    call.respond(OfflineFileList(files))
                }
            }
            page.routes(this)
        }
    }

    private suspend fun checkIn(core: Core, policies: OfflinePolicies, deviceId: Long): OfflinePolicy {
        val device = core.auth.devices().firstOrNull { it.id == deviceId } ?: throw DomainException("auth.error.signIn", DomainException.Kind.UNAUTHORIZED)
        policies.update(device) { it.copy(lastCheckIn = clock()) }
        val rules = policies.of(device)
        val profiles = core.auth.users().mapNotNull { user -> core.auth.userCreatedAt(user.id)?.let { user.id to it } }.toMap()
        return OfflinePolicy(rules.caps, rules.expiry, profiles)
    }
}
