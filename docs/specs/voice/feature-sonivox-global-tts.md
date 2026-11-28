> **Status:** approved; implementation in progress. **Written:** 2026-11-28. **Branch:** feature/sonivox-global-tts.

# SONIVOX becomes AURA's default speech provider

## Goal

Use the user's SONIVOX developer API key as AURA's default speech engine for every assistant-generated spoken utterance: ordinary assistant replies, live voice conversations, spoken task updates, greetings, question prompts and other existing AURA speech paths. Keep all current recognition and agent features working.

The user approved this implementation and explicitly confirmed that SONIVOX is the default everywhere.

## End product

- AURA's Voice settings includes a SONIVOX section with a masked API-key entry, save/replace and remove actions, connection test, voice-profile loading and default voice selection.
- The API key is stored only through AURA's encrypted Android key store. If Android Keystore-backed encryption is unavailable, refuse to persist the key and explain why; never fall back to plaintext storage.
- Every assistant speech output uses one shared speech-provider path. SONIVOX is preferred whenever a valid key is configured.
- The existing local Piper voice is the first fallback. Android system TTS remains the final fallback.
- If SONIVOX fails, AURA speaks through fallback without losing the utterance; later utterances retry SONIVOX automatically.
- Gemini Live remains available for recognition / live input. Its generated audio must not be played when SONIVOX is the selected output provider, preventing double speech.
- Existing voice selection, interruption, listening, captions/status updates, callbacks and audio routing remain functional.

## API contract verified against SONIVOX's developer API documentation

Base URL: `https://sonivox.onrender.com`

- `GET /health`: unauthenticated service health.
- `GET /v1/voices`: `Authorization: Bearer <key>`; returns the account's saved voice profiles.
- `POST /v1/speech`: `Authorization: Bearer <key>`, JSON `{ "text": "...", "voice_id": "...", "lang": "eng" }`; returns a temporary signed `audio_url` (one-hour expiry), not audio bytes.
- The documented developer endpoint limits each text request to 1,000 characters. Long replies must be split into ordered sentence-sized segments and played sequentially.
- Supported language codes include `eng`, `yor`, `hau`, `ibo`, etc. AURA must use a supported code and default to `eng` unless a reliable language choice is available.
- A preset-bound key may have a configured voice; ordinary keys need a valid `voice_id`. The app should load profiles and allow selection rather than assume all keys are preset-bound.
- The legacy `/speak` route and `X-API-Key` authentication are not the v1 contract and must not be used for this integration.

The `/v1/speech/chunk` route appears on the SONIVOX streaming development branch, but the documented production source branch is `sonivox-mvp-ui`. Do not depend on the chunk route until its availability is confirmed in the deployed server's OpenAPI schema.

## Architecture / implementation areas

1. **Secure credentials**
   - Reuse the established encrypted-key-store pattern with a dedicated SONIVOX key identifier.
   - Add a strict fail-closed path: no plaintext fallback for this secret.
   - Never log, display in diagnostics, put in BuildConfig, or commit the key.
2. **SONIVOX client**
   - Add a small HTTP client for health, voice profiles and speech generation.
   - Use HTTPS, bounded timeouts, cancellation, response validation and safe error messages.
   - Never log Authorization headers or signed audio URLs.
3. **Audio playback**
   - Download the short-lived signed WAV promptly and play it using AURA's media/speech audio routing.
   - Support stop/replace, cleanup temporary files, playback completion/failure and serialized segment playback.
   - Preserve the existing status/caption callbacks.
4. **Global speech routing**
   - Make the shared speech manager the single provider-selection point for all ordinary speech callsites.
   - SONIVOX first; Piper second; Android system TTS third.
   - Preserve current local voice preference as the fallback voice.
5. **Voice conversations**
   - Adapt the `VoiceIo` paths so both Moonshine/local recognition and Gemini Live recognition can use SONIVOX for output.
   - For Gemini Live, retain the websocket/microphone/transcript flow but suppress Gemini-generated audio while SONIVOX output is active.
   - Ensure barge-in cancels HTTP/download/playback and reports `onSpoken(false)` exactly once.
6. **Settings and documentation**
   - Add SONIVOX configuration to `VoiceSettingsScreen.kt`, including status, key, profiles and test/preview.
   - Update `presentation/README.md` if UI files/routes are added or repurposed.
   - Preserve existing On-device and Gemini Live settings as fallback/recognition configuration.

## Failure behavior

- Missing key: use existing Piper/system TTS.
- Invalid/revoked key (401): surface a clear settings warning and use fallback; do not repeatedly retry on every sentence until the user changes/tests the key.
- Quota exhausted (402), preset/voice mismatch (403/409), unavailable service (5xx), timeout or network loss: fallback for the current utterance and retain the configuration for a later retry.
- Cancellation / user interruption: stop current request or download where possible, stop playback, clear queued segments and signal incomplete playback once.
- No secret or personally identifying request data in logs.

## Out of scope

- Changing SONIVOX backend authentication or deploying backend changes.
- Embedding a shared API key in AURA or the APK.
- Removing Gemini Live, Moonshine, Piper, Android system TTS or any existing AURA functionality.
- Making the SONIVOX API key impossible to extract from a rooted/compromised device. Android encrypted storage protects it at rest; a key used by a mobile client remains available to the running process and should be scoped/revocable per installation.

## Acceptance criteria

- [ ] SONIVOX key can be saved, masked, tested, replaced and removed in Voice settings.
- [ ] A key is never persisted in plaintext; encryption failure blocks saving.
- [ ] Voice profiles load from the authenticated endpoint and a selected profile persists.
- [ ] Ordinary chat replies use SONIVOX when configured.
- [ ] Voice conversation replies, greetings, notes and task updates use SONIVOX without Gemini double-playback.
- [ ] Long replies are segmented under the API's 1,000-character limit and play in order.
- [ ] Stop, barge-in and conversation end cancel active speech and do not leave audio playing.
- [ ] SONIVOX outage/auth/quota failures fall back to Piper, then Android TTS.
- [ ] A later utterance retries SONIVOX after a transient failure.
- [ ] Existing Gemini Live recognition, Moonshine recognition and current settings remain usable.
- [ ] Unit tests cover API parsing, provider selection, segmentation, fallback and exactly-once completion.
- [ ] Android debug build and relevant tests pass; no API key is required to build the APK.
