package com.ks.streamflix.plugins.offline

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Device
import com.ks.streamflix.api.OfflineCaps
import com.ks.streamflix.api.OfflineExpiry
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

/** What the administrator set for one device; [created] is when that device was paired, so an ID used again inherits nothing. */
@Serializable
internal data class DeviceRules(
    val created: Long,
    val caps: OfflineCaps = OfflineCaps(),
    val expiry: OfflineExpiry = OfflineExpiry(),
    val lastCheckIn: Long? = null,
)

/** `offline.json`, a file only the server's account can read. An unreadable file means the defaults for everyone. */
internal class OfflinePolicies(private val file: Path) {
    @Serializable
    private data class Saved(val devices: Map<Long, DeviceRules> = emptyMap())

    @Volatile private var saved = runCatching { ApiV1.json.decodeFromString<Saved>(Files.readString(file)) }.getOrDefault(Saved())

    fun of(device: Device): DeviceRules = saved.devices[device.id]?.takeIf { it.created == device.createdAt } ?: DeviceRules(device.createdAt)

    @Synchronized
    fun update(device: Device, change: (DeviceRules) -> DeviceRules) = write(saved.copy(devices = saved.devices + (device.id to change(of(device)))))

    @Synchronized
    fun forget(ids: Set<Long>) {
        if (ids.any { it in saved.devices }) write(saved.copy(devices = saved.devices - ids))
    }

    private fun write(next: Saved) {
        val folder = file.toAbsolutePath().parent
        Files.createDirectories(folder)
        val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()
        // Restricted before anything is written into it.
        val part = if (posix) Files.createTempFile(folder, "offline", ".part", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        else Files.createTempFile(folder, "offline", ".part").also(::ownerOnly)
        try {
            Files.writeString(part, ApiV1.json.encodeToString(next))
            runCatching { Files.move(part, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
                .getOrElse { Files.move(part, file, StandardCopyOption.REPLACE_EXISTING) }
        } finally {
            Files.deleteIfExists(part)
        }
        saved = next
    }

    private fun ownerOnly(path: Path) {
        val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return
        view.acl = listOf(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.owner).setPermissions(AclEntryPermission.entries.toSet()).build())
    }
}
