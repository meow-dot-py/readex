<p align="center">
  <img src="assets/icon.svg" width="88" alt="Readex">
</p>

<h1 align="center">Readex</h1>

<p align="center">
  <b>Native Android manga reader for MangaDex.</b><br>
  Direct on-device browsing, controlled offline CBZ downloads, biometric lock, and next-chapter automation.
</p>

<p align="center">
  <img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-FF8953">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-FF8953">
  <img alt="Kotlin and Compose" src="https://img.shields.io/badge/Kotlin%20%2B%20Compose-Material%203-8B92A5">
  <img alt="Offline CBZ" src="https://img.shields.io/badge/Downloads-Offline%20CBZ-8B92A5">
</p>

---

> [!WARNING]
> **Known Issue — MangaDex Personal OAuth Sign-In:** Due to an upstream MangaDex API issue with Personal OAuth Clients (`HTTP 400 · Invalid token sub format` when fetching the authenticated user profile), account sign-in and cloud library sync may currently fail on MangaDex's side. **Browsing, advanced search, reading, offline CBZ downloads, local library tracking, and next-chapter automation all work normally without signing in.**

## Features

* **Direct MangaDex & MangaDex@Home integration** — runs directly on-device with no intermediary backend, respecting global API rate limits and `@Home` image telemetry reporting.
* **Personal OAuth sign-in & library sync** — supports MangaDex Personal OAuth Clients (`client_id`, `client_secret`, username/password + optional TOTP); passwords are discarded immediately and tokens/secrets are encrypted at rest with **Android Keystore (`AES/GCM/NoPadding`)**.
* **Privacy & security** — optional biometric app lock and `FLAG_SECURE` on sensitive/credential screens.
* **Advanced discovery & search** — tag/demographic/status filters, search operators, and author profiles.
* **Reader experience** — smooth paged and vertical reading modes, 1-finger pan, chapter end-card, and scanlation group attribution (opening external chapters in the system browser).
* **Controlled offline CBZ downloads** — saves chapters as standard `.cbz` archives via Android's Storage Access Framework (SAF) with instant race-free pause/resume.
* **Next-chapter automation** — rule engine with periodic WorkManager background checks and new-chapter notifications.

## Download

Grab the latest signed APK from [Releases](https://github.com/meow-dot-py/readex/releases/latest).

## Tech Stack

* **Language / UI:** Kotlin, Jetpack Compose (Material 3), Navigation Compose
* **Data & Media:** OkHttp, Coil, Room + KSP, DataStore, WorkManager
* **Security:** `AndroidKeyStore` (`AES/GCM/NoPadding`), `androidx.biometric`, `FLAG_SECURE`
* **Targets:** Android 8.0+ (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`)

## Documentation

* [`docs/PLAN.md`](docs/PLAN.md) — Architecture, roadmap, and engineering notes.
* [`docs/DESIGN.md`](docs/DESIGN.md) — Dark editorial design tokens and screen specs.
* [`AGENTS.md`](AGENTS.md) — Repository conventions for coding agents.

## Building & Testing

Requires **JDK 17** and **Android SDK Platform 36**.

```bash
./gradlew :app:testDebugUnitTest          # JVM unit tests
./gradlew :app:assembleDebug              # Debug APK
./gradlew :app:assembleRelease            # Signed release APK (uses keystore.properties when present)
./gradlew :app:connectedDebugAndroidTest  # Instrumentation tests on device/emulator
```

## License

MIT — Copyright (c) 2026 Johann 'M' Nestorida. See [LICENSE](LICENSE).
