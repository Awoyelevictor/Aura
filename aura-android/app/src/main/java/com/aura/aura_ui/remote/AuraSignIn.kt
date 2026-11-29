package com.aura.aura_ui.remote

import android.content.Context

/** Compatibility facade retained for existing AURA screens while auth moves to Supabase. */
class AuraSignIn(private val context: Context) {
    suspend fun signIn(activityContext: Context): SignInOutcome = try {
        val label = AuraSupabase.emailLabel(context)
        if (label.isNullOrBlank()) {
            SignInOutcome.Failed("Enter an email address as your account label first.")
        } else {
            val session = AuraSupabase.ensureAnonymousSession(context, label)
            SignInOutcome.Success(session.userId, session.emailLabel, null)
        }
    } catch (e: Exception) {
        SignInOutcome.Failed(e.message ?: "Could not create an AURA session.")
    }
}

sealed interface SignInOutcome {
    data class Success(val uid: String, val email: String?, val displayName: String?) : SignInOutcome
    data object Cancelled : SignInOutcome
    data object NoGoogleAccount : SignInOutcome
    data class Misconfigured(val message: String) : SignInOutcome
    data class Failed(val message: String) : SignInOutcome
}

object AuthState {
    fun isSignedIn(context: Context): Boolean = AuraSupabase.currentUserId(context) != null
    fun email(context: Context): String? = AuraSupabase.emailLabel(context)
    fun uid(context: Context): String? = AuraSupabase.currentUserId(context)
    fun signOut(context: Context) { /* Anonymous sessions remain device-bound by design. */ }
}
