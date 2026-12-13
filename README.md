# Readex

Personal Android manga reader for MangaDex built in Kotlin and Jetpack Compose (`minSdk 26`, `targetSdk 36`).

## Current Status

Readex was migrated here from an early Codex prototype covering a rough Phase 1–2 baseline (online MangaDex browsing, OAuth personal client sign-in, basic library sync, and a functional reader). The codebase is currently queued for an architectural and visual overhaul before implementing Phase 3 (offline CBZ downloads) and Phase 4 (next-chapter automation and notifications).

See:
- [`docs/PLAN.md`](docs/PLAN.md) — Engineering roadmap, architecture target, audit notes, and open decisions.
- [`docs/DESIGN.md`](docs/DESIGN.md) — Visual design tokens and UI spec distilled from [`docs/design/Readex.html`](docs/design/Readex.html).
- [`AGENTS.md`](AGENTS.md) — Conventions and instructions for coding agents working in this repo.

## Build & Test

Requires **JDK 17** and **Android SDK Platform 36**.

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Run instrumentation tests against a connected device or emulator:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

## License

MIT — Copyright (c) 2026 Johann 'M' Nestorida. See [`LICENSE`](LICENSE).
