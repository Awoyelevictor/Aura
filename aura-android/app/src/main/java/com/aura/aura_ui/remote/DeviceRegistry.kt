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
            val due = shouldReport(
                diagnosticsEnabled = true,
                nowMs = now,
                lastReportMs = prefs.getLong(KEY_LAST_REPORT_MS, 0L),
                lastReportedVersionCode = prefs.getLong(KEY_LAST_VERSION_CODE, -1L),
                currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
                rowChanged = prefs.getString(KEY_FINGERPRINT, null) != fingerprint,
            )
            if (!due) return

            AuraSupabase.registerDevice(context, hash, launches)
            prefs.edit()
                .putLong(KEY_LAST_REPORT_MS, now)
                .putLong(KEY_LAST_VERSION_CODE, BuildConfig.VERSION_CODE.toLong())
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
        const val KEY_LAST_VERSION_CODE = "last_version_code"
        const val KEY_FINGERPRINT = "row_fingerprint"
    }
}
