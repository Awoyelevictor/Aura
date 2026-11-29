# AURA Supabase backend

Project reference: `essfubnjtcebjsttpijv`
Project URL: `https://essfubnjtcebjsttpijv.supabase.co`
Region: `eu-west-2`

This project is dedicated to AURA. The detached FOSSA project and the separate ULTRON project are not part of this setup.

## Database foundation

Run/inspect `aura-foundation.sql`. It creates:

- `aura_profiles`: one profile per authenticated user.
- `aura_devices`: per-account device records.
- `aura_app_config`: remotely managed version/update/kill-switch values.

All three tables have RLS enabled. The client can only read/update its own profile and devices; authenticated users can read app configuration but cannot write it.

A private-schema Auth trigger rejects any new or changed Auth email other than the owner's authorised address. A second trigger creates the profile row after an allowed account is created.

## Client configuration

Use the Supabase project URL and a **publishable** key in the Android app. Never put a Supabase secret/service-role key in the APK or GitHub.

For local builds, keep credentials in the git-ignored `aura-android/local.properties` and expose them through Gradle `BuildConfig` fields. For GitHub Actions, use repository Actions secrets. Do not commit either file or secret.

## Dashboard tasks still required

1. Confirm Email provider is enabled.
2. Configure the email template/OTP flow and the app's redirect scheme when the Android auth callback is implemented.
3. Create the initial owner account for the authorised email (or allow its first OTP sign-in); the database trigger rejects every other email.
4. Expose only the three `public` AURA tables through the Data API settings if the project's Data API exposure is not already enabled. Their RLS policies remain mandatory.
5. Configure production SMTP before relying on email OTP delivery at scale. The default email service is intended for testing and has sending limits.

## Android migration status

The backend schema is provisioned and security-advisor checks currently return no lints. The Android source migration is still in progress: Firebase Authentication, Firestore, Remote Config, Analytics, and Crashlytics must be replaced as one coordinated change before Firebase Gradle plugins/configuration can be removed. Do not remove Firebase dependencies piecemeal while those classes are still referenced.
