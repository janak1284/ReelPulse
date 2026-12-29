# ReelPulse — Design System (`DESIGN.md`)

## 1. Visual Philosophy: Minimalist, Borderless Editorial Utility
ReelPulse reads like a calm, precision-typeset journal rather than a boxed analytics dashboard. Clarity comes from **dramatic typographic scale contrast** (`76sp` hero count vs `13sp` metadata), **generous whitespace** (`24dp`–`40dp` vertical rhythm), and subtle **`0.5dp` horizontal hairline dividers**—never from box-in-box cards, shadows, tinted pills, or traffic-light rainbows.

- **Theme Parity**: Full **Light Mode** (warm paper `#FAF9F7`) and **Dark Mode** (obsidian `#09090B`), defaulting to System and overridable in Settings.
- **Single Font**: **Inter** (bundled locally in `app/src/main/res/font/`—zero network downloads) with `fontFeatureSettings = "tnum"` (tabular numerals) on every counter, timestamp, axis tick, and duration.

---

## 2. Hard Design Rules (Strictly Enforced)

1. **Zero Box-in-Box Borders**: Never wrap icon buttons, banners, calendars, stat blocks, or list items in `1dp` rounded card boxes. Lay content directly on `bgCanvas` separated by generous spacing and `0.5dp` horizontal `dividerHairline` rules. Only modal bottom sheets and pickers use an elevated flat fill (`surfaceElevated`), still with zero borders.
2. **Strict Monochrome + Single Accent**: Normal progress, bars, circular day rings, selected states, and interactive controls use **monochrome ink** (`textPrimary` + opacity steps). The single restrained vermilion/coral accent (`accent`) is reserved **strictly** for over-limit states, ≥80% caution, paused tracking warnings, and destructive actions.
3. **No Traffic-Light Rainbow or Status Pills**: Never use green/amber/red tinted squares or pills. Do **not** render an `"Under limit"` badge when everything is normal—surface a quiet inline accent note *only* when a threshold is actually crossed.
4. **No Gradients, No Dots Before Text, No Eyebrow Labels**: Primary numbers always sit on top with supporting metadata strictly below.

---

## 3. Color Tokens (Light & Dark Parity)

All colors are accessed via `ReelPulseTheme.colors`. Never hardcode hex values inside composables.

| Token | Dark Mode | Light Mode | Usage |
|---|---|---|---|
| `bgCanvas` | `#09090B` | `#FAF9F7` | Flat screen canvas (obsidian / warm paper) |
| `surfaceElevated` | `#141417` | `#F1EFEA` | Modal bottom sheets & elevated pickers (no border) |
| `surfaceSecondary` | `#1B1B1F` | `#EAE7E1` | Subtle track fills, pressed sheets |
| `surfacePressed` | `#222226` | `#E0DDD6` | Active press state |
| `dividerHairline` | `#222226` | `#E5E5E0` | `0.5dp` horizontal rules & chart tracks |
| `textPrimary` | `#F4F4F5` | `#111113` | Hero numbers, headings, primary ink, normal bars/rings |
| `textSecondary` | `#8E8E93` | `#6E6E73` | Supporting metadata (strictly below primary text) |
| `textMuted` | `#52525B` | `#A1A1AA` | Empty states, weekday labels, disabled text |
| `accent` | `#E5484D` | `#D9383E` | **Single accent**: over limit, ≥80% caution, paused, destructive |

---

## 4. Typography (`Inter` Only, `tnum`)

| Role | Size / Line Height | Weight | Tracking | Notes |
|---|---|---|---|---|
| `heroCount` | `76sp` / `80sp` | Bold (700) | `-2.5sp` | Today screen hero Reel count (`tnum`) |
| `displayMetric` | `40sp` / `44sp` | Bold (700) | `-1.2sp` | Year total, sheet headlines (`tnum`) |
| `headlineLarge` | `22sp` / `28sp` | SemiBold (600) | `-0.4sp` | History month switcher, Settings title |
| `headlineMedium` | `20sp` / `26sp` | SemiBold (600) | `-0.3sp` | 3-column typographic stat numbers (`tnum`) |
| `titleMedium` | `15sp` / `21sp` | Medium (500) | `-0.1sp` | Session counts, setting titles |
| `bodyMedium` | `14sp` / `20sp` | Regular (400) | `0sp` | Descriptions, paused alert text |
| `labelSmall` | `13sp` / `18sp` | Medium (500) | `0sp` | Dates, metadata, timestamps (`tnum`) |

---

## 5. Layout, Rhythm & Motion

- **Horizontal Screen Margin**: `20dp` across all 3 screens.
- **Vertical Rhythm**: `24dp`–`40dp` breathing room between major sections; `0.5dp` `dividerHairline` rules instead of card containers.
- **Touch Targets**: All icon buttons, rows, and text actions maintain `>= 44dp`–`48dp` interactive targets.
- **Motion (`ReelPulseMotion.kt`)**:
  - Snappy Spring: `spring(dampingRatio = 0.82f, stiffness = 520f)` (buttons, selected day circle).
  - Smooth Spring: `spring(dampingRatio = 0.86f, stiffness = 320f)` (progress hairline, sheet transitions).
  - Respects `Settings.Global.ANIMATOR_DURATION_SCALE` (instant transitions when reduced motion is enabled).

---

## 6. Clean 3-Screen Architecture (No Bottom Bar)

Navigation uses **Jetpack Navigation 3** with zero bottom navigation bar:
- `Home` (Start Destination): Pure, calm **Today** screen.
- `History(year, month)`: Calendar + full Month & Year Analysis (opened via top-right Calendar icon).
- `Settings`: Borderless editorial Limits & Settings (opened via top-right Settings icon).

### A. `HomeScreen.kt` — Pure, Calm "Today"
Zero calendar grid, zero analytics cards, zero `"Under limit"` pill.
1. **Borderless Top Bar** (`56dp`, `20dp` horizontal padding): Quiet date (`Tue, 29 Dec`, `14sp` Medium `textSecondary`) on left; two borderless `44dp` icons on right (Calendar → `History`, Settings → `Settings`).
2. **Whisper-Quiet Paused Strip** (conditional): Borderless single row (`Tracking paused` in `accent` on left, `Enable →` text action on right) with `0.5dp` hairline below.
3. **Hero Centerpiece** (`44dp` top / `36dp` bottom padding): `76sp` Bold `RollingCounterText` + ` / 25` (`24sp` Regular `textSecondary`), razor-thin `3dp` progress track (`dividerHairline` track, `textPrimary` fill, `accent` only at ≥100%, `1dp × 7dp` tick at 80%), single inline metadata row (`1m watched · 5s avg · 2d streak`), and quiet inline accent note **only** at ≥80% / ≥100%.
4. **`0.5dp` Hairline Divider**.
5. **Today's Sessions Feed**: Quiet header (`Today's sessions` + count) and borderless `56dp` rows separated by `0.5dp` hairlines (`18:04` | `8 reels` / `Reels tab` | `4m 12s`). Quiet centered empty state when 0 sessions.

### B. `HistoryScreen.kt` — Calendar + Full Month & Year Analysis
1. **Borderless Top Bar**: Back icon + interactive `December 2026 ▾` button (`20sp` SemiBold, opens elevated borderless Month & Year picker sheet) + text/underline toggle (`Month` | `Year`).
2. **Month View**:
   - Borderless `HorizontalPager` calendar directly on `bgCanvas`: circular `1.5dp` progress rings around day numbers (0 reels → plain, under limit → monochrome arc, over limit → coral ring, selected → solid `textPrimary` fill with inverted canvas text + spring scale + haptic tick).
   - `0.5dp` hairline → Selected Day inline summary & borderless session rows (collapsible if > 3).
   - `0.5dp` hairline → Month Breakdown: 3-column typographic stat row (`Daily avg | Total | Peak hour`), thin `4dp`–`6dp` vertical bar chart (monochrome ink, coral only for over-limit days, dashed hairline quota line, drag/tap scrubbing), hairline horizontal bars for entry surfaces + late-night %, and quiet ghost button `Share monthly receipt` (exports monochrome editorial PNG via `FileProvider`).
3. **Year View**:
   - `< 2026 >` switcher, `40sp` yearly total, and 3-column typographic stats (`Best month | Daily avg | Under limit`), where `Best month` evaluates months with at least `3` tracked days (falling back to any tracked month if none qualify).
   - **365-Day Discipline Matrix**: Borderless 53-week × 7-day dot/rounded-square grid directly on `bgCanvas` with month initials (`J F M A M J J A S O N D`), faint hairline dots for empty/future days, 3 monochrome ink opacity levels (`35%`, `65%`, `100%`) for tracked under-limit days, coral accent for over-limit days, auto-scrolled to latest active month, and interactive tap/scrub caption (`Dec 15 · 30 reels (over limit)`).
   - **3×4 Monthly Ring Grid (`Jan`–`Dec`)**: Borderless grid of `44dp` circular rings (`2dp` stroke) matching the Month tab aesthetic — faint hairline circle + `—` for empty months; monochrome under-limit arc + coral over-limit arc + 3-letter month inside + `<avg>/d` below for active months. Staggered `20ms` entrance animation, spring press scale + haptic tick, tapping jumps directly into that month.

### C. `SettingsScreen.kt` — Borderless Editorial Settings & Limits
Back button + `Limits & Settings` (`20sp` SemiBold). Full-width rows separated by `0.5dp` hairlines with `28dp` vertical gaps between groups (`Quota`, `Dynamic Island`, `Appearance`, `Data`), and quiet single-line footer (`ReelPulse · Offline & open source`).
- **Precision Tick-Ruler Scrubber (`PrecisionRulerScrubber.kt`)**: Replaces all default Material 3 `Slider`s for quota limits (`5..200` Fixed Daily Limit, `5..50` Adaptive Taper Goal Floor). Borderless `56dp` graduated `Canvas` ruler with `1dp` vertical ticks (minor `10dp`, medium/5 `16dp`, major/10 `22dp` with tabular `10/20/30` labels), stationary `2dp` center needle, subtle per-tick edge alpha fade, horizontal drag + decay fling + integer snap + haptic tick per integer step. Tapping the `RollingCounterText` value opens a minimal numeric input dialog.

### D. Dynamic Island & Adaptive Icon
- **Collapsed Pill**: Pure flat `#09090B` fill with `1dp` `#222226` border, `Inter` Bold white tabular text (`14` left, `reels` right).
- **App Icon**: Solid `#0F1419` background with minimal geometric pulse-line frame (adaptive + monochrome layer).
