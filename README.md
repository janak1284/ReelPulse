# ReelPulse

**A calm, 100% offline Instagram Reels counter and daily attention budget for Android.**

[![Zero Internet](https://img.shields.io/badge/INTERNET%20permission-none-111113?style=flat-square)](PRIVACY.md)
[![Min SDK 26](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-111113?style=flat-square)](app/build.gradle.kts)
[![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-111113?style=flat-square)](app/build.gradle.kts)
[![MIT License](https://img.shields.io/badge/License-MIT-111113?style=flat-square)](LICENSE)

ReelPulse helps you stay aware of short-form video consumption without blocking Instagram DMs, Feed, or Stories—and without sending a single byte off your device.

---

## Screenshots

| Today (Dark) | Today (Light) | Month Calendar | Year Matrix | Settings |
| :---: | :---: | :---: | :---: | :---: |
| ![Home Dark](docs/screenshots/home_dark.png) | ![Home Light](docs/screenshots/home_light.png) | ![History Month](docs/screenshots/history_month_dark.png) | ![History Year](docs/screenshots/history_year_dark.png) | ![Settings](docs/screenshots/settings_dark.png) |

---

## Highlights

- **Pure "Today" Home Screen** — Dramatic typographic counter (`14 / 25`), razor-thin progress track with an `80%` tick mark, inline watch time & streak metadata, and today's session feed. Zero bottom navigation bar, zero boxed filler cards.
- **Full Month & Year History** — Swipeable monthly calendar with circular quota rings (`1.5dp` stroke), per-day drill-down sessions, daily bar chart, 24-hour binge distribution, entry surface breakdown (`Reels tab`, `DM shared`, `Explore`), and a **365-day Discipline Matrix + 3×4 Monthly Ring Grid** in Year view.
- **Adaptive Taper & Fixed Limits** — Start with an uncapped 7-day baseline, gently taper down toward your daily goal floor (with precision graduated tick-ruler scrubbers), or enforce a fixed daily cap (`5–200 reels/day`).
- **Reels-Only Blocking + Mindful Snooze** — Blocks only the Reels viewer at `100%` so DMs, Feed, and Stories stay open. Includes a single-use daily `+5` emergency snooze protected by a 30-second cooldown and written intention.
- **Dynamic Island + In-App Calibration** — Explicit finite state machine (`HIDDEN`, `COLLAPSED_PILL`, `EXPANDED_CARD`, `YIELDED`, `BLOCKED`) with 1.5s `AUTO` hysteresis between native Android `ProgressStyle` Live Updates and the touch-safe camera-cutout overlay. Includes a live-preview X/Y/Width calibration sheet.
- **Banking & UPI Coexistence** — Ships a **1-tap "Pause ReelPulse" Quick Settings tile** (`disableSelf()` without navigating through System Settings), a 30-second inactivity scope watchdog, dynamically gated interactive-window inspection, and an optional **Lite Mode (`PACKAGE_USAGE_STATS`)** with zero Accessibility Service enabled.
- **Zero-Network Editorial Exports** — Export local history to JSON/CSV or generate a shareable monochrome PNG monthly receipt completely offline via `FileProvider`.
- **Full Light & Dark Parity** — Borderless warm-paper (`#FAF9F7`) and deep OLED (`#09090B`) themes using `Inter` (`tnum`) with a single restrained coral accent (`#E5484D` / `#D9383E`) reserved strictly for caution, over-limit, and alert states.

---

## Architecture

```mermaid
flowchart LR
    IG["Instagram App"] -->|"Scoped events"| A11Y["ReelPulseAccessibilityService\n(30s watchdog)"]
    IG -.->|"Optional Lite Mode"| US["UsageStatsInstagramTracker"]

    A11Y --> CLF["InstagramUiClassifier"]
    CLF --> DET["ReelDetectorStateMachine\n(Dwell + SHA-256 dedupe)"]
    DET --> REPO["DefaultReelRepository"]
    US --> REPO

    REPO --> ROOM[("Room SQLite\n(Local only)")]
    REPO --> DS[("DataStore\n(Preferences)")]

    DET --> FSM["IslandStateMachine\n(1.5s AUTO hysteresis)"]
    FSM --> OVL["AccessibilityOverlayController\n(Cutout Pill / Blocker)"]
    FSM --> LIVE["LiveUpdateIslandPublisher\n(ProgressStyle)"]

    TILE["BankingPauseTileService\n(1-tap disableSelf)"] -.-> A11Y
    REPO --> UI["Jetpack Compose + Nav 3\n(Home / History / Settings)"]
```

---

## Banking & UPI Apps FAQ

**Why do some Indian banking or UPI apps warn about ReelPulse?**  
Many banking/UPI apps perform broad RASP (Runtime Application Self-Protection) checks that flag *any* enabled Android Accessibility Service—even when it is strictly scoped to `com.instagram.android` and holds zero internet permission.

**How does ReelPulse handle this?**
1. **1-Tap Quick Settings Pause Tile (Precision Mode):** Tap **Pause ReelPulse** in Quick Settings to immediately call `disableSelf()` and turn off Accessibility with one tap. ReelPulse posts a silent, dismissible notification to jump straight back to Accessibility Settings when you're done. Add the tile directly from **Settings → Tracking & Banking**.
2. **Reduced Surface Area:** Outside active Instagram sessions (and after a 30-second inactivity watchdog or screen-off), the service restores `packageNames = ["com.instagram.android"]`. `FLAG_RETRIEVE_INTERACTIVE_WINDOWS` is disabled by default whenever Notification Listener coexistence is active or Smart Yield is off.
3. **Lite Mode (Zero Accessibility):** Switch **Settings → Tracking engine** to **Lite** to track daily Instagram time budgets using `UsageStatsManager` (`PACKAGE_USAGE_STATS`) with **no Accessibility Service enabled at all**.

### Other Common Questions

- **Does ReelPulse support Dual / Parallel Apps (cloned Instagram)?**  
  Precision Mode scopes specifically to `com.instagram.android` in the primary user profile. Cloned/work-profile instances run under a separate Android user ID and are not intercepted by the main Accessibility Service.
- **Does ReelPulse support Instagram Lite?**  
  No—Instagram Lite (`com.instagram.lite`) uses a different UI hierarchy and is intentionally outside Precision Mode's classifier scope.
- **Why does Lite Mode only show recent days?**  
  Android's `UsageStatsManager.queryEvents(...)` retains raw foreground/background events for a limited rolling window (typically **7–10 days**, varying by OEM). Precision Mode stores history indefinitely in your local Room database.

---

## Build from Source

Requires **JDK 17** and **Android SDK 36** (`minSdk 26`).

```bash
git clone https://github.com/janak1284/ReelPulse.git
cd ReelPulse

# Run unit & Robolectric tests, lint, and build debug APK
./gradlew testDebugUnitTest lintDebug assembleDebug

# Build minified release APK (unsigned unless signing env vars are set)
./gradlew assembleRelease
```

### Optional Release Signing

ReelPulse never commits keystores or falls back to the debug key for release builds. To produce a signed release APK, export these environment variables:

```bash
export KEYSTORE_PATH=/path/to/release.jks
export KEYSTORE_PASSWORD=...
export KEY_ALIAS=...
export KEY_PASSWORD=...
./gradlew assembleRelease
```

In GitHub Actions (`.github/workflows/release.yml`), add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` as repository secrets.

---

## Privacy & Security

- **Zero `INTERNET` permission** — enforced in CI on every push and pull request.
- **No backups** — `android:allowBackup="false"` plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **No stored content** — captions, usernames, and video URLs are never saved. See [PRIVACY.md](PRIVACY.md) for full details.

---

## Contributing & License

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

Licensed under the [MIT License](LICENSE) © 2026 Janak Anand Patel.
