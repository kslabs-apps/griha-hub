package com.ks.streamflix.plugins.folderwatch

import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.ServerPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.isDirectory

/**
 * Plugin `folder-watch`: watches every library folder (and the folders inside) and rescans a library
 * [quietMillis] after its files stop changing, so a film copied in appears without a manual scan.
 * New libraries, and drives plugged in or pulled out, are noticed within 10 seconds; every library is also rescanned every
 * [fullRescanMillis], for changes the system did not report (network drives).
 */
class FolderWatchPlugin(
    private val quietMillis: Long = 10_000,
    private val fullRescanMillis: Long = 6 * 60 * 60 * 1000L,
    private val libraryCheckMillis: Long = 10_000,
) : ServerPlugin {
    override val id = "folder-watch"

    override fun install(context: PluginContext) {
        val libraries = context.core.libraries
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var watcher: WatchService? = null
        val keys = ConcurrentHashMap<WatchKey, Pair<Long, Path>>() // key -> (library, folder)
        val watched = ConcurrentHashMap.newKeySet<Path>()
        val pending = ConcurrentHashMap<Long, Job>()

        fun register(libraryId: Long, root: Path) {
            val w = watcher ?: return
            if (!root.isDirectory()) return
            runCatching {
                Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (watched.add(dir)) {
                            // LOW sensitivity: on macOS the JDK polls every 30 s (HIGH is 2 s, MEDIUM is 10 s); native watchers ignore it.
                            val registered = runCatching {
                                val key = runCatching {
                                    dir.register(w, arrayOf(ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY), com.sun.nio.file.SensitivityWatchEventModifier.LOW)
                                }.getOrElse { dir.register(w, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY) }
                                keys[key] = libraryId to dir
                            }
                            if (registered.isFailure) watched.remove(dir)
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                        FileVisitResult.SKIP_SUBTREE

                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult =
                        FileVisitResult.CONTINUE
                })
            }
        }

        /** A rescan once the library has been quiet for a moment (a copy changes a file many times). */
        fun scheduleScan(libraryId: Long) {
            pending.put(libraryId, scope.launch {
                delay(quietMillis)
                runCatching { libraries.scan(libraryId) }
                pending.remove(libraryId)
            })?.cancel()
        }

        // Which folders were there at the last check: a drive plugged in or pulled out is noticed.
        val present = ConcurrentHashMap<Pair<Long, String>, Boolean>()

        /** Stops watching [root] (its drive is gone), so it is registered again when it returns. */
        fun unregister(root: Path) {
            keys.entries.filter { it.value.second.startsWith(root) }.forEach { (key, value) -> key.cancel(); keys.remove(key); watched.remove(value.second) }
        }

        context.onStarted {
            watcher = FileSystems.getDefault().newWatchService()
            scope.launch {
                while (isActive) {
                    runCatching {
                        libraries.libraries().forEach { lib ->
                            lib.folders.forEach { folder ->
                                val root = Paths.get(folder)
                                val there = root.isDirectory()
                                val before = present.put(lib.id to folder, there)
                                if (there) {
                                    if (before != true) register(lib.id, root)
                                } else {
                                    unregister(root)
                                }
                                // Changed since the last check: rescan marks its items unavailable, or available again.
                                if (before != null && before != there) scheduleScan(lib.id)
                            }
                        }
                    }
                    delay(libraryCheckMillis)
                }
            }
            scope.launch(Dispatchers.IO) {
                val w = watcher ?: return@launch
                while (isActive) {
                    val key = try { w.take() } catch (_: ClosedWatchServiceException) { break } catch (_: InterruptedException) { break }
                    val (libraryId, dir) = keys[key] ?: run { key.cancel(); null } ?: continue
                    key.pollEvents().forEach { event ->
                        val child = (event.context() as? Path)?.let(dir::resolve)
                        // A new folder is watched too (a film copied in with its own folder).
                        if (event.kind() == ENTRY_CREATE && child != null && child.isDirectory()) register(libraryId, child)
                    }
                    if (!key.reset()) { keys.remove(key); watched.remove(dir) }
                    scheduleScan(libraryId)
                }
            }
            scope.launch {
                while (isActive) {
                    delay(fullRescanMillis)
                    runCatching { libraries.libraries().forEach { libraries.scan(it.id) } }
                }
            }
        }
        context.onStopped {
            scope.cancel()
            runCatching { watcher?.close() }
        }
    }
}
