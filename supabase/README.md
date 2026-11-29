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

AURA's Android client now uses Supabase anonymous sign-in; enable the Anonymous Sign-Ins provider in the dashboard before testing the APK. The user will not receive an OTP, email link, or password prompt. The app can display the owner's email as a local account label, but that typed email is **not verified identity** and is not stored as a verified Auth email. Supabase persists the anonymous session on the device; clearing app data or reinstalling can lose that session.

The database Auth trigger permits anonymous users and continues to reject non-anonymous email accounts except the owner's authorised email. Anonymous sessions are not proof that the person entering an email owns it. Treat this as a personal-use convenience, not strong account security.

## Client configuration

Use the Supabase project URL and a **publishable** key in the Android app. Never put a Supabase secret/service-role key in the APK or GitHub.

The Android client uses the project URL and the Supabase **publishable** key. A publishable key is designed for public clients; all access is constrained by Auth and RLS. Never embed a secret/service-role key.

## Dashboard tasks still required

1. Enable Supabase anonymous sign-ins in Auth provider settings.
2. Confirm only the intended AURA public tables are exposed through the Data API. Their RLS policies remain mandatory.
3. Keep abuse protection/rate limits enabled; anonymous sign-up can be abused if the publishable key and endpoint are public.

## Android migration status

The migration branch now contains a Supabase REST/Auth client with Keystore-backed encrypted session storage, anonymous onboarding, device registration, RPC-based block checks, remote app config, and opt-in telemetry. Firebase Auth, Firestore, Remote Config, Analytics and Crashlytics dependencies have been removed from the Android app build. AURA's existing local-LAN WebRTC/PIN signaling is left intact; it is not replaced by a cloud relay.

Before runtime validation, enable anonymous sign-ins and confirm Data API exposure for `aura_devices`, `aura_app_config`, and `aura_telemetry` in the Supabase dashboard. Then build, run tests, and verify signup, refresh, device upsert, config fetch, block RPC, telemetry opt-out, and WebRTC pairing.
