# AURA Supabase backend

Project reference: `essfubnjtcebjsttpijv`
Project URL: `https://essfubnjtcebjsttpijv.supabase.co`
Region: `eu-west-2`

This project is dedicated to AURA. The detached FOSSA project and the separate ULTRON project are not part of this setup.

## Database foundation

Run/inspect `aura-foundation.sql`. It creates:

- `aura_profiles`: one profile per authenticated session.
- `aura_devices`: per-session device records.
- `aura_app_config`: remotely managed version/update/kill-switch values.

All three tables have RLS enabled. The client can only read/update its own profile and devices; authenticated sessions can read app configuration but cannot write it.

## Sign-in model: no verification

AURA is configured for Supabase anonymous sign-in. The user will not receive an OTP, email link, or password prompt. The app can display the owner's email as a local account label, but that typed email is **not verified identity** and is not stored as a verified Auth email. Supabase persists the anonymous session on the device; clearing app data or reinstalling can lose that session.

The database Auth trigger permits anonymous users and continues to reject non-anonymous email accounts except the owner's authorised email. Anonymous sessions are not proof that the person entering an email owns it. Treat this as a personal-use convenience, not strong account security.

## Client configuration

Use the Supabase project URL and a **publishable** key in the Android app. Never put a Supabase secret/service-role key in the APK or GitHub.

For local builds, keep credentials in the git-ignored `aura-android/local.properties` and expose them through Gradle `BuildConfig` fields. For GitHub Actions, use repository Actions secrets. Do not commit either file or secret.

## Dashboard tasks still required

1. Enable Supabase anonymous sign-ins in Auth provider settings.
2. Confirm only the intended AURA public tables are exposed through the Data API. Their RLS policies remain mandatory.
3. Keep abuse protection/rate limits enabled; anonymous sign-up can be abused if the publishable key and endpoint are public.

## Android migration status

The database foundation and anonymous-session schema are provisioned. The Android source migration is still in progress: Firebase Authentication, Firestore, Remote Config, Analytics, Crashlytics, and the Realtime Database signaling path must be replaced or intentionally retained as a coordinated decision before Firebase Gradle plugins/configuration can be removed. Do not remove Firebase dependencies piecemeal while those classes are still referenced.
