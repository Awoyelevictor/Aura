package com.aura.aura_ui.remote

import android.content.Context
import android.os.Build
import android.util.Log
import com.aura.aura_ui.BuildConfig
import com.aura.aura_ui.data.preferences.DiagnosticsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Registers a minimal, privacy-scoped device record in AURA's Supabase project. */
@Singleton
class DeviceRegistry @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun reportLaunch() {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val launches = prefs.getLong(KEY_LAUNCHES, 0L) + 1L
            prefs.edit().putLong(KEY_LAUNCHES, launches).apply()
            if (!DiagnosticsStore.isEnabled(context)) return

            val now = System.currentTimeMillis()
            val hash = DeviceIdentity.deviceHash(context)
            val fingerprint = "${hash.orEmpty()}|${Build.MANUFACTURER}|${Build.MODEL}|${BuildConfig.VERSION_NAME}"
            val due = now - prefs.getLong(KEY_LAST_REPORT_MS, 0L) >= REPORT_INTERVAL_MS ||
                prefs.getString(KEY_FINGERPRINT, null) != fingerprint
            if (!due) return

            AuraSupabase.registerDevice(context, hash)
            prefs.edit()
                .putLong(KEY_LAST_REPORT_MS, now)
                .putString(KEY_FINGERPRINT, fingerprint)
                .apply()
            Log.i(TAG, "AURA device registry updated")
        } catch (e: Exception) {
            // Device reporting is best-effort and must never block app startup.
            Log.w(TAG, "Supabase device registry update failed: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "DeviceRegistry"
        const val PREFS_NAME = "aura_device_registry"
        const val KEY_LAUNCHES = "launches"
        const val KEY_LAST_REPORT_MS = "last_report_ms"
        const val KEY_FINGERPRINT = "row_fingerprint"
        const val REPORT_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
