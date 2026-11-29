package com.aura.aura_ui.data.preferences

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's diagnostics preference controls device registration and Supabase usage events.
 * Turning it off stops those writes; the blocklist and remote app-config checks remain active
 * because they enforce owner-managed availability. It does not delete data already sent.
 * Retention and deletion are managed in the AURA Supabase project.
 */
object DiagnosticsStore {
    private const val PREFS_NAME = "aura_settings"
    private const val KEY_ENABLED = "diagnostics_enabled"

    private val _enabled = MutableStateFlow(true)

    /** Observed by the Settings row; read directly by the registry writer. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var hydrated = false

    fun hydrate(context: Context) {
        if (hydrated) return
        hydrated = true
        _enabled.value = prefs(context).getBoolean(KEY_ENABLED, true)
    }

    /**
     * Synchronous read for callers outside composition (the registry runs at
     * process start, before any screen exists). Hydrates on first use so it is
     * never wrong just because no UI has been shown yet.
     */
    fun isEnabled(context: Context): Boolean {
        hydrate(context)
        return _enabled.value
    }

    fun setEnabled(context: Context, value: Boolean) {
        hydrated = true
        _enabled.value = value
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }


    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
