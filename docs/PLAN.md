# Readex Engineering Plan & Audit

## 1. Product Goal

Build a clean, personal Android manga reader for MangaDex in Kotlin + Jetpack Compose with:
- English UI matching the dark editorial design in [`docs/DESIGN.md`](DESIGN.md) and [`docs/design/Readex.html`](design/Readex.html).
- Immediate browsing/reading without sign-in, plus optional MangaDex Personal OAuth Client integration for synced library, custom lists, follows, and read markers (with offline mutation queue).
- Smooth, reliable fullscreen reader (vertical scroll with mixed-width normalization, RTL/LTR paged modes, Fit width / Fit page / Original size, pinch + double-tap zoom, exact page + relative offset resume, next/previous chapter navigation).
- Controlled offline `.cbz` downloads with space limits and clean deletion/recovery.
- Per-series "next chapter only" auto-download automation with Wi-Fi gating and Android notifications.

---

## 2. Audit of Migrated Baseline (v0.2.1 from Codex)

### Worth Keeping
- Working Gradle 9.3.1 wrapper + AGP 9.1.0 + Kotlin 2.2.10 + JDK 17 setup (`minSdk 26`, `targetSdk 36`).
- `SessionVault` concept (Android Keystore `AES/GCM/NoPadding` encryption for OAuth secrets/tokens; password discarded post-login).
- Safe stage-specific OAuth error mapping (`tokenFailure`), avoiding raw server error leakage.
- MangaDex@Home reporting (`https://api.mangadex.network/report`) and server-rotation-safe page keying (`/data/<hash>/<filename>`).
- Account-scoped offline sync concept and fixture-based test design (`LibrarySyncTest`).
- Bookmark vector icon (`res/drawable/readex.xml`).

### Problems to Fix Before Phase 3–4
1. **Unmaintainable code style & flat layout**: All 7 files live in one package with heavily compressed/minified formatting, ~18 `rememberSaveable` vars inside `App()`, and no ViewModel/UI-state separation.
2. **Missing real libraries**: Uses raw `HttpsURLConnection`, hand-rolled `BitmapFactory` + in-memory `LruCache` (no disk cache for covers/pages), `SharedPreferences` instead of DataStore, and a Java `LibraryDb.java` storing entire JSON blobs in a single `(owner, name, value)` table.
3. **Hardcoded `contentRating = safe` bug**: Both catalog and `AccountRepo.downloadLibrary()` drop any manga not rated `safe` (silently hiding `suggestive` titles from the user's own MangaDex library!).
4. **UI far behind the mockup**: No bottom navigation bar, plain text `ListItem`s in Library (no covers), bare manga detail screen (no cover art, metadata, or auto-download toggle), Home duplicates Explore instead of showing the hero card / library shelf / storage / activity summary, and no Material icons.
5. **Reader rough edges**:
   - Retrying a single failed page increments `revision++` and refetches the entire chapter manifest.
   - Pinch zoom mutates layout dimensions every pointer frame instead of using smooth graphics-layer/transform zoom + pan.
   - No next/previous chapter button at chapter end.
   - Settings drawer is an unstyled dump of chips instead of the compact floating card from the mockup.
6. **Test coverage**: Zero fast JVM unit tests; everything requires booting an emulator.

---

## 3. Target Architecture (Reform Plan)

### Build & Dependencies
- Migrate Gradle files to Kotlin DSL (`build.gradle.kts`, `settings.gradle.kts`) + Version Catalog (`gradle/libs.versions.toml`) + optional `keystore.properties` release signing.
- **Networking**: `OkHttp` + `kotlinx.serialization` (type-safe DTOs instead of manual `org.json` parsing) + shared token-bucket rate limiter.
- **Images**: `Coil 3` (disk + memory caching for covers and chapter art, proper coroutine cancellation) + custom `@Home` fetcher/interceptor for telemetry & concurrency control.
- **Persistence**:
  - `Room` in Kotlin (via KSP) with normalized relational tables: `manga`, `chapter`, `reading_progress`, `library_entry`, `custom_list`, `custom_list_item`, `read_marker`, `pending_mutation`, `download_record`, `series_rule`, `deleted_chapter_tombstone`, `activity_log`.
  - `DataStore Preferences` for reader settings, language filters, content ratings, storage folder URI, quota limit, Wi-Fi rule.
  - `SessionVault` (Keystore AES/GCM) hardened against `KeyPermanentlyInvalidatedException` / keystore corruption.
- **Background work**: `WorkManager` for offline sync flush, chapter downloads (resumable & recoverable), and periodic update checks.
- **UI**: Jetpack Compose + Material 3 + `material-icons-extended` + Navigation Compose + `ViewModel` / `StateFlow` + `Instrument Serif` & `DM Sans` fonts (bundled locally for offline fidelity).

### Package Layout
```text
app/src/main/java/<package>/
├── data/
│   ├── local/        # Room DB, DAOs, entities, DataStore, SessionVault
│   ├── remote/       # OkHttp client, rate limiter, MangaDex API, OAuth, @Home reporter
│   └── repository/   # CatalogRepository, AccountRepository, ReaderRepository, DownloadRepository
├── domain/
│   ├── model/        # Clean immutable domain models
│   └── rules/        # Pure Kotlin next-chapter rule engine (60 -> 61), filename/CBZ rules
├── worker/           # SyncWorker, DownloadWorker, ReleaseCheckWorker, NotificationHelper
└── ui/
    ├── theme/        # Colors, Typography, Shapes matching DESIGN.md
    ├── components/   # Reusable cover cards, status pills, bottom nav, top bar
    ├── home/
    ├── explore/
    ├── library/
    ├── manga/        # Series detail + chapters + auto-download baseline picker
    ├── reader/       # Fullscreen reader + gesture/zoom controller + settings card
    ├── downloads/
    └── rules/        # Languages, storage folder/quota, Wi-Fi, notifications, content ratings
```

---

## 4. Phased Roadmap

### Phase 2.5 — Foundation & UI Overhaul (Recommended Next Step)
- Migrate to Kotlin DSL + Room (KSP) + OkHttp + Coil + DataStore + ViewModel + Navigation Compose.
- Implement the full dark editorial visual theme and 5-tab navigation shell (`Home`, `Explore`, `Library`, `Downloads`, `Rules`) matching [`docs/DESIGN.md`](DESIGN.md).
- Rebuild Home (hero Continue Reading card with cover + progress, Library preview, Discover / Recently Updated), Explore (search + genre/language/sort filters + infinite scroll), Library (cover grid, status count pills, search, custom list cards with cover stacks), Manga Detail (cover, synopsis, status selector, read markers, language filter), and Reader (smooth zoom/pan, per-page retry, mixed-width Fit Width, next/prev chapter, clean settings card).
- Fix content rating handling (configurable, defaulting to `safe` + `suggestive`, never silently hiding library entries).
- Add JVM unit tests for API parsing, OAuth error mapping, and offline sync queue.

### Phase 3 — Controlled Offline Downloads (`.cbz`)
- Manual chapter download + pause/resume/cancel + recovery after crash/interruption (write to temp file, verify page count & integrity, atomically finalize).
- Storage backend via SAF user-chosen folder (`Readex/<Manga>/Ch 061 [EN].cbz` with volume when applicable) or managed storage + export *(see Open Decisions)*.
- Editable quota (default `250 MB`), storage meter, list of saved chapters with size/location/read badge, delete single or "Delete all read".
- Deliberate-delete tombstones so deleted chapters are never auto-redownloaded.
- Reader opens local `.cbz` seamlessly in airplane mode.

### Phase 4 — Next-Chapter Automation, Notifications & Release APK
- Pure, heavily unit-tested rule engine:
  - Per-series baseline (`lastFinishedChapter` inferred from local/MangaDex read history, or manual `"I've finished chapter..."` picker when ambiguous).
  - Given finished `N`, accept `N + 1` in any enabled language (`en`, `es`, `es-la`); pick earliest published edition and stick to it; ignore older reuploads (`43`), extra editions of `N + 1`, and defer gaps (`N + 2`) until `N + 1` finishes; leave specials/unnumbered/volume-resets for manual selection.
- Periodic `WorkManager` check (~hourly) + check on app open & manual refresh.
- Decoupled Android notifications (notify immediately when `N + 1` appears; queue actual download for Wi-Fi if Wi-Fi-only is enabled; tapping notification opens chapter).
- Handle lost folder permissions, full quota, expired tokens gracefully with actionable UI states.
- Signed personal release APK using `keystore.properties`.

---

## 5. Open Decisions (Pending M's Sign-off)

1. **Offline storage model (Phase 3)**:
   - `plan.md` specifies **SAF user-chosen visible folder** (`Readex/<manga>/Ch 061 [EN].cbz`).
   - Codex's `README.md` switched to **app-private storage + manual CBZ export**.
   - *Recommendation*: Stick to `plan.md` (direct SAF folder with persistent URI permission) so files are immediately visible and deletable from any Android file manager, with temp staging in app cache before atomic copy into SAF.
2. **Content rating default**:
   - Currently hardcoded to `safe` only (hides `suggestive` manga like many mainstream seinen/shonen titles, even inside your own library).
   - *Recommendation*: Default catalog to `safe` + `suggestive` (configurable in Rules, with optional `erotica`), and **never** hide titles that already belong to the user's MangaDex library.
3. **Application ID**:
   - Keep `app.readex.reader` (preserves upgrade path if Readex 0.2.x is already installed on your phone) or change to `dev.nestorida.readex` (matches `NotasApp` convention)?
4. **Execution order**:
   - Do **Phase 2.5 (architectural + visual overhaul)** first so Phases 3 & 4 build on clean Room/OkHttp/Coil/Compose foundations, rather than piling downloads & WorkManager on top of the Codex monolith.
