# Readex

A native Android manga reader for [MangaDex](https://mangadex.org/) built with **Kotlin + Jetpack Compose**, featuring personal OAuth sync, controlled offline CBZ downloads via SAF, advanced search, biometric app lock, and automated next-chapter checks.

---

## Features

* **Direct MangaDex & MangaDex@Home integration** — runs directly on-device with no intermediary backend, respecting global API rate limits and `@Home` image telemetry reporting.
* **Personal OAuth sign-in & library sync** — supports MangaDex Personal OAuth Clients (`client_id`, `client_secret`, username/password + optional TOTP); passwords are discarded immediately and tokens/secrets are encrypted at rest with **Android Keystore (`AES/GCM/NoPadding`)**.
* **Privacy & security** — optional biometric app lock and `FLAG_SECURE` on sensitive/credential screens.
* **Advanced discovery & search** — tag/demographic/status filters, search operators, and author profiles.
* **Reader experience** — smooth paged and vertical reading modes, 1-finger pan, chapter end-card, and scanlation group attribution (opening external chapters in the system browser).
* **Controlled offline CBZ downloads** — saves chapters as standard `.cbz` archives via Android's Storage Access Framework (SAF) with instant race-free pause/resume.
* **Next-chapter automation** — rule engine with periodic WorkManager background checks and new-chapter notifications.

---

## Download

Grab the latest signed APK from the [Releases](https://github.com/meow-dot-py/readex/releases/latest) page.

---

## Tech Stack

* **Language / UI:** Kotlin, Jetpack Compose (Material 3), Navigation Compose
* **Data & Media:** OkHttp, Coil, Room + KSP, DataStore, WorkManager
* **Security:** `AndroidKeyStore` (`AES/GCM/NoPadding`), `androidx.biometric`, `FLAG_SECURE`
* **Targets:** Android 8.0+ (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`)

---

## Documentation

* [`docs/PLAN.md`](docs/PLAN.md) — Architecture, roadmap, and engineering notes.
* [`docs/DESIGN.md`](docs/DESIGN.md) — Dark editorial design tokens and screen specs.
* [`AGENTS.md`](AGENTS.md) — Repository conventions for coding agents.

---

## Building & Testing

Requires **JDK 17** and **Android SDK Platform 36**.

```bash
# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build signed release APK (uses keystore.properties when present)
./gradlew :app:assembleRelease

# Run instrumentation tests on a connected device/emulator
./gradlew :app:connectedDebugAndroidTest
```

---

## License

MIT — Copyright (c) 2026 Johann 'M' Nestorida. See [LICENSE](LICENSE).
