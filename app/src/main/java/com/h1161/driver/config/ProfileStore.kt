package com.h1161.driver.config

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Stage 09: Persists and broadcasts the active DeviceProfile across UI and TabletService.
 */
class ProfileStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): DeviceProfile {
        val raw = prefs.getString(KEY_ACTIVE_PROFILE, null)
        val profile = if (raw.isNullOrBlank()) DeviceProfile() else DeviceProfile.fromJson(raw)
        _activeProfile.value = profile
        return profile
    }

    fun save(profile: DeviceProfile) {
        val json = profile.toJson()
        prefs.edit().putString(KEY_ACTIVE_PROFILE, json).apply()
        _activeProfile.value = profile
    }

    fun exportToFile(profile: DeviceProfile): File {
        val outDir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(outDir, EXPORT_FILENAME)
        file.writeText(profile.toJson())
        return file
    }

    companion object {
        private const val PREFS_NAME = "h1161_driver_prefs"
        private const val KEY_ACTIVE_PROFILE = "active_profile_json"
        const val EXPORT_FILENAME = "h1161_profile.json"

        private val _activeProfile = MutableStateFlow(DeviceProfile())
        val activeProfile: StateFlow<DeviceProfile> = _activeProfile
    }
}
