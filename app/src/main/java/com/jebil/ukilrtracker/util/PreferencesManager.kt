package com.jebil.ukilrtracker.util

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class PreferencesManager(private val context: Context) {
    
    private val HAS_ACCEPTED_DISCLAIMER = booleanPreferencesKey("has_accepted_disclaimer")

    val hasAcceptedDisclaimer: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[HAS_ACCEPTED_DISCLAIMER] ?: false
        }

    suspend fun setDisclaimerAccepted() {
        context.dataStore.edit { preferences ->
            preferences[HAS_ACCEPTED_DISCLAIMER] = true
        }
    }
}
