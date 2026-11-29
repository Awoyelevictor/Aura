package com.aura.aura_ui.remote

import android.content.Context
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aura.aura_ui.BuildConfig
import com.aura.aura_ui.agent.conversation.PersonaOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal Supabase Auth + PostgREST client for AURA.
 *
 * The publishable key is public client configuration. The service-role key must never be shipped
 * in this app. Anonymous JWTs are persisted in Android Keystore-backed encrypted preferences.
 */
object AuraSupabase {
    private const val BASE_URL = "https://essfubnjtcebjsttpijv.supabase.co"
    private const val PUBLISHABLE_KEY = "sb_publishable_A8nGK2YzsC1Jj0E_YpHM5Q_PkBh3FVm"
    private const val SESSION_PREFS = "aura_supabase_session"
    private const val LABEL_PREFS = "aura_account_label"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    data class Session(val userId: String, val accessToken: String, val emailLabel: String?)
    data class BlockVerdict(val blocked: Boolean, val message: String?)

    private fun sessionPrefs(context: Context) = EncryptedSharedPreferences.create(
        context.applicationContext,
        SESSION_PREFS,
        MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun emailLabel(context: Context): String? =
        context.getSharedPreferences(LABEL_PREFS, Context.MODE_PRIVATE)
            .getString("email_label", null)

    fun setEmailLabel(context: Context, value: String) {
        context.getSharedPreferences(LABEL_PREFS, Context.MODE_PRIVATE)
            .edit().putString("email_label", value.trim().take(254)).apply()
    }

    fun currentUserId(context: Context): String? =
        runCatching { sessionPrefs(context).getString("user_id", null) }.getOrNull()

    suspend fun ensureAnonymousSession(context: Context, label: String? = null): Session =
        withContext(Dispatchers.IO) {
            if (!label.isNullOrBlank()) setEmailLabel(context, label)
            val prefs = sessionPrefs(context)
            val savedUser = prefs.getString("user_id", null)
            val savedToken = prefs.getString("access_token", null)
            val expiresAt = prefs.getLong("expires_at", 0L)
            if (!savedUser.isNullOrBlank() && !savedToken.isNullOrBlank()) {
                if (expiresAt > System.currentTimeMillis() / 1000L + 60L) {
                    return@withContext Session(savedUser, savedToken, emailLabel(context))
                }
                val refreshed = refreshSession(context, prefs.getString("refresh_token", null))
                if (refreshed != null) return@withContext refreshed
            }

            val response = request(
                method = "POST",
                path = "/auth/v1/signup",
                body = JSONObject().put("data", JSONObject()).toString(),
                authenticated = false,
            )
            val user = response.optJSONObject("user")
                ?: throw IOException("Supabase did not return an anonymous user.")
            val access = response.optString("access_token")
            val refresh = response.optString("refresh_token")
            if (access.isBlank() || refresh.isBlank()) throw IOException("Supabase returned an incomplete session.")
            val expiresIn = response.optLong("expires_in", 3600L)
            val id = user.optString("id")
            if (id.isBlank()) throw IOException("Supabase returned no user ID.")
            prefs.edit()
                .putString("user_id", id)
                .putString("access_token", access)
                .putString("refresh_token", refresh)
                .putLong("expires_at", System.currentTimeMillis() / 1000L + expiresIn)
                .apply()
            Session(id, access, emailLabel(context))
        }

    private fun refreshSession(context: Context, refreshToken: String?): Session? {
        if (refreshToken.isNullOrBlank()) return null
        return runCatching {
            val response = request(
                method = "POST",
                path = "/auth/v1/token?grant_type=refresh_token",
                body = JSONObject().put("refresh_token", refreshToken).toString(),
                authenticated = false,
            )
            val user = response.optJSONObject("user") ?: JSONObject()
            val id = user.optString("id").ifBlank { currentUserId(context).orEmpty() }
            val access = response.optString("access_token")
            val refresh = response.optString("refresh_token")
            if (id.isBlank() || access.isBlank() || refresh.isBlank()) return null
            sessionPrefs(context).edit()
                .putString("user_id", id)
                .putString("access_token", access)
                .putString("refresh_token", refresh)
                .putLong("expires_at", System.currentTimeMillis() / 1000L + response.optLong("expires_in", 3600L))
                .apply()
            Session(id, access, emailLabel(context))
        }.getOrNull()
    }

    suspend fun registerDevice(context: Context, deviceHash: String?, launches: Long) = withContext(Dispatchers.IO) {
        val session = ensureAnonymousSession(context)
        val hash = deviceHash?.takeIf { it.isNotBlank() } ?: return@withContext
        val payload = JSONObject()
            .put("user_id", session.userId)
            .put("device_hash", hash)
            .put("account_hash", DeviceIdentity.accountHash(session.userId) ?: JSONObject.NULL)
            .put("manufacturer", Build.MANUFACTURER.take(64))
            .put("model", Build.MODEL.take(64))
            .put("android_version", (Build.VERSION.RELEASE ?: "").take(32))
            .put("app_version", BuildConfig.VERSION_NAME.take(48))
            .put("display_name", PersonaOwner.get(context).orEmpty().take(48))
            .put("device", Build.DEVICE.take(64))
            .put("android_sdk", Build.VERSION.SDK_INT)
            .put("android_release", (Build.VERSION.RELEASE ?: "").take(32))
            .put("version_code", BuildConfig.VERSION_CODE)
            .put("version_name", BuildConfig.VERSION_NAME.take(48))
            .put("build_type", if (BuildConfig.DEBUG) "debug" else "release")
            .put("locale", java.util.Locale.getDefault().toString().take(32))
            .put("time_zone", java.util.TimeZone.getDefault().id.take(64))
            .put("launches", launches)
        request(
            method = "POST",
            path = "/rest/v1/aura_devices?on_conflict=user_id,device_hash",
            body = payload.toString(),
            token = session.accessToken,
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    suspend fun checkBlock(context: Context, deviceHash: String?, accountHash: String?): BlockVerdict =
        withContext(Dispatchers.IO) {
            val session = ensureAnonymousSession(context)
            val result = request(
                method = "POST",
                path = "/rest/v1/rpc/aura_check_device_block",
                body = JSONObject()
                    .put("p_device_hash", deviceHash ?: JSONObject.NULL)
                    .put("p_account_hash", accountHash ?: JSONObject.NULL)
                    .toString(),
                token = session.accessToken,
            )
            BlockVerdict(
                blocked = result.optBoolean("blocked", false),
                message = result.optString("message").takeIf { it.isNotBlank() && it != "null" },
            )
        }

    suspend fun reportEvent(context: Context, eventName: String, payload: JSONObject) = withContext(Dispatchers.IO) {
        val session = ensureAnonymousSession(context)
        val row = JSONObject()
            .put("user_id", session.userId)
            .put("event_name", eventName.take(64))
            .put("payload", payload)
        request(
            method = "POST",
            path = "/rest/v1/aura_telemetry",
            body = row.toString(),
            token = session.accessToken,
            prefer = "return=minimal",
        )
    }

    suspend fun fetchAppConfig(context: Context): Map<String, String> = withContext(Dispatchers.IO) {
        val session = ensureAnonymousSession(context)
        val array = requestArray(
            path = "/rest/v1/aura_app_config?select=config_key,config_value",
            token = session.accessToken,
        )
        buildMap {
            for (i in 0 until array.length()) {
                val row = array.optJSONObject(i) ?: continue
                val key = row.optString("config_key")
                val value = row.opt("config_value")
                if (key.isNotBlank()) put(key, value?.toString().orEmpty().trim('"'))
            }
        }
    }

    private fun request(
        method: String,
        path: String,
        body: String,
        authenticated: Boolean = true,
        token: String? = null,
        prefer: String? = null,
    ): JSONObject {
        val builder = Request.Builder()
            .url(BASE_URL + path)
            .header("apikey", PUBLISHABLE_KEY)
            .header("Accept", "application/json")
            .method(method, body.toRequestBody(jsonType))
        if (authenticated && token != null) builder.header("Authorization", "Bearer $token")
        else if (!authenticated) builder.header("Authorization", "Bearer $PUBLISHABLE_KEY")
        if (prefer != null) builder.header("Prefer", prefer)
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).optString("message") }.getOrNull()
                throw IOException(message?.takeIf { it.isNotBlank() } ?: "Supabase request failed (${response.code}).")
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun requestArray(path: String, token: String): org.json.JSONArray {
        val builder = Request.Builder()
            .url(BASE_URL + path)
            .header("apikey", PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $token")
            .get()
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Supabase config request failed (${response.code}).")
            return org.json.JSONArray(text)
        }
    }
}
