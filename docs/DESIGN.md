# Readex Visual Design System

Distilled from [`docs/design/Readex.html`](design/Readex.html) and [`docs/design/screenshots/`](design/screenshots/).

## Palette (Dark Editorial — Default)

| Token | Hex | Usage |
|---|---|---|
| `Paper` (background) | `#17181C` | Main screen background, bottom nav bar |
| `Sidebar / Elevated` | `#1C1D22` | Subtle elevated panels |
| `Card / Surface` | `#222329` | Cards, inputs, search bars, bottom sheets |
| `SurfaceVariant` | `#25262C` | Unselected filter pills, reader settings panel (`#25262D`) |
| `CoverPlaceholder` | `#31323A` | Cover/thumbnail loading background |
| `Border / Line` | `#393A43` | 1 dp hairline card/input/divider borders |
| `Ink` (onBackground) | `#F2EFEC` | Primary warm off-white text |
| `Muted` | `#B5B3BC` | Secondary metadata, subtitles |
| `Accent` (primary) | `#FF8953` | Primary buttons, progress bars, brand icon bg, active indicators |
| `AccentSoft` | `#FF9B69` | Links, warm serif highlights, eyebrow labels (`#FFAE82`) |
| `OnAccent` | `#211610` | Text/icons on accent buttons |
| `AccentContainer` | `#392A26` | Active bottom nav pill, active filter pill (`#422D28` + `#805442` border) |
| `StatusCompletedBg` | `#263B35` | Completed badge background (`#ADE0C6` text) |
| `StatusNeutralBg` | `#36323E` | On-hold / Plan-to-read / Rereading badge (`#E6DCE8` text) |
| `WarnBg` | `#463329` | Waiting for Wi-Fi / space warning badge (`#FFC597` text) |
| `Danger` | `#FF9A92` | Destructive actions (delete chapter, clear read) |
| `ReaderCanvas` | `#101115` | Fullscreen reader backdrop |

### Hero Card Gradient
- Linear gradient `#27262D` → `#332A31` with a warm radial glow (`#573E38`) behind the tilted cover art (`~6°` rotation, `#E5A98B` subtle border, drop shadow) and `#514047` card border.

## Typography

- **Display / Section Headings**: `Instrument Serif` — used for `Readex` wordmark, Hero manga title, and editorial section headers (`In your library`, `Activity`, `Downloads`, `Beyond your library`, `Recently updated`).
- **Page Titles & UI**: `DM Sans` — ExtraBold tight-tracked screen titles (`Home`, `Explore`, `Library`, `Downloads`, `Rules`), Medium/Bold body, metadata, chips, and buttons.
- Bundle `.ttf` files in `app/src/main/res/font/` so typography works 100% offline with zero network font latency.

## Navigation Shell

- **Top bar**: Orange rounded bookmark badge + `Readex` serif wordmark on the left; notification bell icon button (with accent unread dot) + `Connect MangaDex` / username pill on the right.
- **Bottom navigation (5 tabs)**:
  1. `Home`
  2. `Explore`
  3. `Library`
  4. `Downloads`
  5. `Rules`
- Active tab uses a subtle rounded container (`#392A26`) with warm peach icon & label (`#FFAD84`).

## Screen Layout Highlights

- **Home**: Search bar → Hero *Continue reading* / *Last read* card (with tilted cover, chapter/lang, progress bar, `Continue` + `Chapters` buttons) → Activity card → *In your library* 2-column cover grid → Downloads storage meter card → *Beyond your library* 3-column shelf → *Recently updated* 3-column shelf.
- **Explore**: Search bar + primary `Search` button → 2-column `Genre` and `Language` dropdowns → Curated shelves when idle (*Beyond your library*, *Recently updated*, *Popular*) or live paginated results grid when searching/filtering.
- **Library**: Underline mode tabs (`Reading status` / `My lists`) → Count pills (`All`, `Reading`, `Plan to read`, `On hold`, `Rereading`, `Completed`, `Dropped`) → Library search input → 2-column cover grid with status badges. `My lists` shows cards with visibility tag, count, and overlapping mini cover stack.
- **Reader**:
  - True fullscreen (`#101115`) with hidden system bars.
  - Idle corner pill: `1 / 26 · Menu` (bottom-right, translucent `#18191CDA`, subtle border).
  - Tapped chrome:
    - Top bar: `Exit` button, Title + `Ch. · LANG · Group`, Settings sliders icon button.
    - Floating settings card above bottom bar: `Mode`, `Fit`, `Zoom (- / % / + / Reset)`, plus page-loading controls (`Simultaneous loads`, `Pages to preload`).
    - Bottom bar: `Previous`, page counter + accent slider, `Next` (turns into primary `Finish` button on final page).
