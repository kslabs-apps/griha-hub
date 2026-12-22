package com.ks.streamflix.server

import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.server.data.Store
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoreIndexesTest {
    private val expectedIndexes = setOf(
        "item_library_available",
        "item_fingerprint",
        "session_last_used",
        "session_user_id",
    )

    private fun indexNames(file: Path): Set<String> = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { conn ->
        conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT name FROM sqlite_master WHERE type = 'index' AND name IS NOT NULL").use { rs ->
                buildSet {
                    while (rs.next()) add(rs.getString(1))
                }
            }
        }
    }

    private fun queryPlan(file: Path, sql: String): String = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { conn ->
        conn.createStatement().use { stmt ->
            stmt.executeQuery("EXPLAIN QUERY PLAN $sql").use { rs ->
                buildString {
                    while (rs.next()) {
                        if (isNotEmpty()) append('\n')
                        append(rs.getString("detail"))
                    }
                }
            }
        }
    }

    @Test fun freshStoreCreatesExpectedIndexesAndPlansUseThem() {
        val dir = Files.createTempDirectory("sf-indexes-fresh")
        val file = dir.resolve("streamflix.db")
        Store.open(file).use { store ->
            runBlocking {
                store.run {
                    addUser("owner", "hash", owner = true)
                    addSession("tok", 1L)
                    addLibrary("Movies", LibraryKind.MOVIES, listOf("/movies"))
                }
            }
        }
        val indexes = indexNames(file)
        assertTrue(expectedIndexes.all { it in indexes }, "missing indexes: ${expectedIndexes - indexes} (have $indexes)")
        assertTrue(queryPlan(file, "SELECT * FROM item WHERE library_id = 1 AND available = 1").contains("item_library_available"))
        assertTrue(queryPlan(file, "SELECT * FROM item WHERE fingerprint = 'abc' AND fingerprint IS NOT NULL").contains("item_fingerprint"))
        assertTrue(queryPlan(file, "DELETE FROM session WHERE last_used < 100").contains("session_last_used"))
        assertTrue(queryPlan(file, "DELETE FROM session WHERE user_id = 1").contains("session_user_id"))
    }

    @Test fun existingV1AndV3DatabasesGainIndexesWithoutDataLoss() {
        val dir = Files.createTempDirectory("sf-indexes-migrate")

        val v1 = dir.resolve("v1.db")
        Files.copy(Path.of("src/main/sqldelight/databases/1.db"), v1, StandardCopyOption.REPLACE_EXISTING)
        DriverManager.getConnection("jdbc:sqlite:$v1").use { conn ->
            conn.createStatement().execute("PRAGMA user_version = 1")
            conn.createStatement().execute("INSERT INTO library(name, kind, created_at) VALUES ('Movies', 'MOVIES', 1)")
        }
        Store.open(v1).use { store ->
            val libs = runBlocking { store.run { libraries() } }
            assertEquals(listOf("Movies"), libs.map { it.name })
        }
        assertTrue(expectedIndexes.all { it in indexNames(v1) })

        val v3 = dir.resolve("v3.db")
        Files.copy(Path.of("src/main/sqldelight/databases/3.db"), v3, StandardCopyOption.REPLACE_EXISTING)
        DriverManager.getConnection("jdbc:sqlite:$v3").use { conn ->
            conn.createStatement().execute("PRAGMA user_version = 3")
            conn.createStatement().execute("INSERT INTO library(name, kind, created_at, display_name) VALUES ('Shows', 'SHOWS', 1, 'My Shows')")
        }
        Store.open(v3).use { store ->
            val libs = runBlocking { store.run { libraries() } }
            assertEquals(listOf("My Shows"), libs.map { it.displayName })
        }
        assertTrue(expectedIndexes.all { it in indexNames(v3) })
    }
}
