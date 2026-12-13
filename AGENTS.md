# AGENTS.md — Readex

## Project Overview

Readex is a personal, `$0`-budget Android manga reader for MangaDex written in Kotlin and Jetpack Compose.
- **Target platform**: Android (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`), JDK 17.
- **UI language**: English.
- **Data source**: MangaDex public API + MangaDex@Home directly from the device (no backend server).
- **Auth**: MangaDex Personal OAuth Client (`client_id`, `client_secret`, `username`, `password`, optional `totp`). Discard password immediately after token exchange; encrypt client secret and OAuth tokens using Android Keystore (`AES/GCM/NoPadding`).

## Key References

- [`docs/PLAN.md`](docs/PLAN.md) — Current audit, target architecture, phased roadmap, and open product decisions.
- [`docs/DESIGN.md`](docs/DESIGN.md) — Dark editorial visual spec, color tokens, typography, and screen layouts.
- [`docs/design/Readex.html`](docs/design/Readex.html) and [`docs/design/screenshots/`](docs/design/screenshots/) — Visual reference mockup.
- [`docs/reference/mangadex-api.yaml`](docs/reference/mangadex-api.yaml) — Local copy of the MangaDex OpenAPI schema.

## Engineering Rules

1. **No code-golfing**: Keep Kotlin clean, idiomatic, properly formatted, and split into focused packages (`data/`, `domain/`, `ui/`).
2. **Use the real Android stack**: Prefer standard, maintained Android/Kotlin libraries (OkHttp, Coil, Kotlin Room + KSP, DataStore, WorkManager, Navigation Compose, Lifecycle ViewModel) instead of hand-rolling fragile primitives (`HttpsURLConnection`, raw `BitmapFactory` caches, Java Room JSON-blob tables).
3. **Never leak secrets**: Never log or persist user passwords, OAuth tokens, or client secrets in plaintext. Keep `FLAG_SECURE` on credential screens. Sanitize remote OAuth error payloads before surfacing them in the UI.
4. **Respect MangaDex@Home rules**:
   - Send accurate `@Home` telemetry reports to `https://api.mangadex.network/report` for `*.mangadex.network` image fetches.
   - Respect API rate limits globally (shared across foreground UI and WorkManager background jobs).
   - Credit scanlation groups and MangaDex; open `externalUrl` chapters in the external browser.
5. **Account isolation**: Every cached library record and pending offline write must be scoped by MangaDex user ID so switching accounts never replays writes onto another account.
6. **Testing**: Write fast JVM unit tests (`app/src/test/`) for domain logic (chapter progression rules, OAuth error mapping, filename/CBZ builders, sync state) and keep `androidTest` focused on Android-specific behavior (Keystore encryption, Room migrations, SAF/WorkManager).

## Build Commands (Windows PowerShell)

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
```
