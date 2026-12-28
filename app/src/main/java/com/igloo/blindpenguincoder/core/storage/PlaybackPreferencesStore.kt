package com.igloo.blindpenguincoder.core.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class PlaybackPreferencesStore(private val dataStore: DataStore<Preferences>) {

    val hevcCopyEnabled: Flow<Boolean> = dataStore.data.map { it[HEVC_COPY] ?: true }

    suspend fun saveHevcCopyEnabled(enabled: Boolean) {
        dataStore.edit { it[HEVC_COPY] = enabled }
    }

    /** The viewer can only withdraw what the device check found, never add to it (§11.7). */
    suspend fun hlsVideoCodecs(deviceCodecs: String?): String? =
        deviceCodecs.takeIf { hevcCopyEnabled.first() }

    private companion object {
        val HEVC_COPY = booleanPreferencesKey("hevc_copy")
    }
}
