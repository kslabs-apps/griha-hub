package com.ks.streamflix.server.plugin

import com.ks.streamflix.server.data.StreamflixDb

/** What the core keeps in the data folder. */
internal fun coreData(dir: java.nio.file.Path) = StoredData(
    databases = listOf(
        StoredDatabase(
            "streamflix.db", StreamflixDb.Schema,
            sessions = listOf(CopyRule("session", "DELETE FROM session")),
            credentials = listOf(
                CopyRule("device", "DELETE FROM device"),
                CopyRule("user", "UPDATE user SET password_hash = ''"),
            ),
            required = true,
        ),
    ),
    settings = listOf(StoredSetting("server-name") { fileBytes(dir.resolve("server-name")) }),
    replaced = listOf("identity", "stream-key", "stream-key.sealed", "cache"),
)
