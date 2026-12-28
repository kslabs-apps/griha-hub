package com.ks.streamflix.client

import com.ks.streamflix.client.settings.SettingsStore
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdateStore

/** The suite's GitHub repository for Griha Hub releases and update manifest lookups. */
const val GRIHA_HUB_REPO = "kslabs-apps/griha-hub"

/** The suite update manifest key for Griha Hub. */
const val GRIHA_HUB_MANIFEST_APP = "griha-hub"

/**
 * Adapts [SettingsStore] to ks-core's [UpdateStore]. Reads the legacy `update.auto` preference
 * once when [UpdateEngine.AUTOMATIC] has not been written yet so existing choices survive upgrade.
 */
class SettingsUpdateStore(private val settings: SettingsStore) : UpdateStore {
    override fun get(key: String): String? {
        val current = settings.getString(key)
        if (current != null || key != UpdateEngine.AUTOMATIC) return current
        return settings.getString(LEGACY_AUTO_KEY)
    }

    override fun put(key: String, value: String?) {
        settings.putString(key, value)
        if (key == UpdateEngine.AUTOMATIC && settings.getString(LEGACY_AUTO_KEY) != null) {
            settings.putString(LEGACY_AUTO_KEY, null)
        }
    }

    private companion object {
        const val LEGACY_AUTO_KEY = "update.auto"
    }
}
