package com.aolon.gtr3maps.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bridgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "gtr3_bridge_prefs")

data class SavedBridgeConfig(
    val savedMac: String? = null,
    val savedName: String? = null,
    val bridgeEnabled: Boolean = false
)

class BridgePreferences(private val context: Context) {
    private val keyMac = stringPreferencesKey("saved_mac")
    private val keyName = stringPreferencesKey("saved_name")
    private val keyBridgeEnabled = booleanPreferencesKey("bridge_enabled")

    val configFlow: Flow<SavedBridgeConfig> = context.bridgeDataStore.data.map { prefs ->
        SavedBridgeConfig(
            savedMac = prefs[keyMac],
            savedName = prefs[keyName],
            bridgeEnabled = prefs[keyBridgeEnabled] ?: false
        )
    }

    suspend fun saveDevice(mac: String, name: String) {
        context.bridgeDataStore.edit { prefs ->
            prefs[keyMac] = mac
            prefs[keyName] = name
        }
    }

    suspend fun setBridgeEnabled(enabled: Boolean) {
        context.bridgeDataStore.edit { prefs ->
            prefs[keyBridgeEnabled] = enabled
        }
    }
}
