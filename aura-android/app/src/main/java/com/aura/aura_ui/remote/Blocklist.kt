package com.aura.aura_ui.remote

import android.content.Context
import android.util.Log

/** Cached, server-checked device/account block verdict backed by Supabase RPC. */
object Blocklist {
    private const val TAG = "Blocklist"
    private const val PREFS = "aura_blocklist_cache"
    private const val KEY_BLOCKED = "blocked"
    private const val KEY_MESSAGE = "message"
    private const val KEY_CHECKED_AT = "checked_at_ms"
    private const val KEY_CHECKED_KEYS = "checked_keys"

    const val CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
    const val DEFAULT_MESSAGE: String = "AURA has been disabled on this device."
    private const val SUSPENDED_MESSAGE = "This device has been suspended by the owner."

    data class Verdict(val blocked: Boolean, val message: String?)

    suspend fun check(context: Context): Verdict {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cached = Verdict(prefs.getBoolean(KEY_BLOCKED, false), prefs.getString(KEY_MESSAGE, null))
        val session = runCatching { AuraSupabase.ensureAnonymousSession(context) }
            .onFailure { Log.w(TAG, "Supabase session unavailable: ${it.message}") }
            .getOrNull() ?: return cached

        val deviceHash = DeviceIdentity.deviceHash(context)
        val accountHash = DeviceIdentity.accountHash(session.userId)
        val keys = listOfNotNull(deviceHash, accountHash)
        val keyTag = keys.joinToString(",")
        val due = isCheckDue(
            nowMs = System.currentTimeMillis(),
            lastCheckMs = prefs.getLong(KEY_CHECKED_AT, 0L),
            keysChanged = prefs.getString(KEY_CHECKED_KEYS, null) != keyTag,
        )
        if (!due || keys.isEmpty()) return cached

        val remote = runCatching {
            val result = AuraSupabase.checkBlock(context, deviceHash, accountHash)
            Verdict(result.blocked, result.message)
        }.onFailure { Log.w(TAG, "Supabase blocklist lookup failed: ${it.message}") }.getOrNull()
        val decided = decide(remote, cached.blocked, cached.message)
        if (remote != null) {
            prefs.edit()
                .putBoolean(KEY_BLOCKED, decided.blocked)
                .putString(KEY_MESSAGE, decided.message)
                .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
                .putString(KEY_CHECKED_KEYS, keyTag)
                .apply()
        }
        return decided
    }

    fun cached(context: Context): Verdict {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return decide(null, prefs.getBoolean(KEY_BLOCKED, false), prefs.getString(KEY_MESSAGE, null))
    }

    internal fun isCheckDue(nowMs: Long, lastCheckMs: Long, keysChanged: Boolean): Boolean {
        if (lastCheckMs <= 0L || keysChanged) return true
        val elapsed = nowMs - lastCheckMs
        return elapsed < 0L || elapsed >= CHECK_INTERVAL_MS
    }

    internal fun decide(remote: Verdict?, cachedBlocked: Boolean, cachedMessage: String?): Verdict =
        remote ?: Verdict(cachedBlocked, cachedMessage?.takeIf { cachedBlocked })
}
