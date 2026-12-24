package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.exposureDataStore: DataStore<Preferences> by preferencesDataStore(name = "exposure_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("app_language")
        val SHOW_HISTOGRAM = booleanPreferencesKey("show_histogram")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ONLINE_BLUR_CONSENT = booleanPreferencesKey("online_blur_upload_consent")
        val CLOUDFLARE_WORKER_URL = stringPreferencesKey("cloudflare_blur_worker_url")
    }

    val languageFlow: Flow<String> = context.exposureDataStore.data.map { prefs ->
        prefs[Keys.LANGUAGE] ?: "en"
    }

    val showHistogramFlow: Flow<Boolean> = context.exposureDataStore.data.map { prefs ->
        prefs[Keys.SHOW_HISTOGRAM] ?: true
    }

    val isDarkThemeFlow: Flow<Boolean> = context.exposureDataStore.data.map { prefs ->
        prefs[Keys.DARK_THEME] ?: false
    }

    /**
     * null = user has not been asked yet, true = consented to ephemeral upload, false = declined (on-device only)
     */
    val onlineBlurConsentFlow: Flow<Boolean?> = context.exposureDataStore.data.map { prefs ->
        prefs[Keys.ONLINE_BLUR_CONSENT]
    }

    /**
     * Public Cloudflare Worker URL (non-secret endpoint, e.g. https://exposure-lens-blur-worker.<sub >.workers.dev).
     * Never stores API tokens or secrets.
     */
    val cloudflareWorkerUrlFlow: Flow<String> = context.exposureDataStore.data.map { prefs ->
        prefs[Keys.CLOUDFLARE_WORKER_URL] ?: ""
    }

    suspend fun setLanguage(langCode: String) {
        context.exposureDataStore.edit { prefs ->
            prefs[Keys.LANGUAGE] = langCode
        }
    }

    suspend fun setShowHistogram(visible: Boolean) {
        context.exposureDataStore.edit { prefs ->
            prefs[Keys.SHOW_HISTOGRAM] = visible
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.exposureDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = dark
        }
    }

    suspend fun setOnlineBlurConsent(granted: Boolean?) {
        context.exposureDataStore.edit { prefs ->
            if (granted == null) {
                prefs.remove(Keys.ONLINE_BLUR_CONSENT)
            } else {
                prefs[Keys.ONLINE_BLUR_CONSENT] = granted
            }
        }
    }

    suspend fun setCloudflareWorkerUrl(url: String) {
        context.exposureDataStore.edit { prefs ->
            prefs[Keys.CLOUDFLARE_WORKER_URL] = url.trim().trimEnd('/')
        }
    }
}
