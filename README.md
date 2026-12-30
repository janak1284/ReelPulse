# ReelPulse

**A calm, 100% offline Instagram Reels counter and daily attention budget for Android.**

[![Downloads](https://img.shields.io/github/downloads/janak1284/ReelPulse/total)](https://github.com/janak1284/ReelPulse/releases)
[![Zero Internet](https://img.shields.io/badge/INTERNET%20permission-none-111113?style=flat-square)](PRIVACY.md)
[![Min SDK 26](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-111113?style=flat-square)](app/build.gradle.kts)
[![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-111113?style=flat-square)](app/build.gradle.kts)
[![MIT License](https://img.shields.io/badge/License-MIT-111113?style=flat-square)](LICENSE)

ReelPulse exists for one job: **counting individual Reels and curbing dopamine-driven scrolling**—not generic whole-app timers. It keeps Instagram DMs, Feed, and Stories open while never sending a single byte off your device.

---

## Installation

### Why Play Protect Blocks Browser Downloads

Google Play Protect's **Enhanced Fraud Protection** automatically blocks APKs downloaded through web browsers or messaging apps if they declare `BIND_ACCESSIBILITY_SERVICE` or `BIND_NOTIFICATION_LISTENER_SERVICE`—even when the app declares **zero `INTERNET` permission** and is 100% open source.

### 3 Clean Install Paths

1. **Obtainium (Recommended — Auto Signed Updates)**
   - Add `https://github.com/janak1284/ReelPulse` in [Obtainium](https://github.com/ImranR98/Obtainium).
2. **ADB from Computer (Keeps Play Protect On)**
   ```bash
   sha256sum -c SHA256SUMS.txt
   adb install -r ReelPulse-v1.0.1.apk
   ```
3. **Temporary Play Protect Pause (Phone Only)**
   - Open **Google Play Store → Profile → Play Protect → Settings** and temporarily toggle off **Scan apps with Play Protect**.
   - Install `ReelPulse-v1.0.1.apk`.
   - Immediately turn **Scan apps with Play Protect** back on.

### Official Release Signing Fingerprint

Verify that any APK you download was signed by the official ReelPulse release key:

```text
SHA-256: f0e7d72a3222d7e29c74ecd07abfa43057871f1fee23fdcf5ecf3f49c4267c8e
```

---

## Screenshots

| Today (Dark) | Today (Light) | Month Calendar | Year Matrix | Settings | Island Calibration |
| :---: | :---: | :---: | :---: | :---: | :---: |
| ![Home Dark](docs/screenshots/home_dark.png) | ![Home Light](docs/screenshots/home_light.png) | ![History Month](docs/screenshots/history_month_dark.png) | ![History Year](docs/screenshots/history_year_dark.png) | ![Settings](docs/screenshots/settings_dark.png) | ![Island Calibration](docs/screenshots/calibration_dark.png) |

---

## Highlights

- **Per-Reel Counting (Not App Timers)** — Counts each Reel you actually dwell on (ignoring quick skips and deduplicating back-scrolls) so you see the true volume of short-form clips watched.
- **Pure "Today" Home Screen** — Dramatic typographic counter (`14 / 25`), razor-thin progress track with an `80%` tick mark, inline watch time & streak metadata, and today's session feed. Zero bottom navigation bar, zero boxed filler cards.
- **Full Month & Year History** — Swipeable monthly calendar with circular quota rings (`1.5dp` stroke), per-day drill-down sessions, daily bar chart, 24-hour binge distribution, entry surface breakdown (`Reels tab`, `DM shared`, `Explore`), and a **365-day Discipline Matrix + 3×4 Monthly Ring Grid** in Year view.
- **Adaptive Taper & Fixed Limits** — Start with an uncapped 7-day baseline, gently taper down toward your daily goal floor (with precision graduated tick-ruler scrubbers), or enforce a fixed daily cap (`5–500 reels/day`).
- **Reels-Only Blocking + Mindful Snooze** — Blocks only the Reels viewer at `100%` so DMs, Feed, and Stories stay open. Includes a single-use daily `+5` emergency snooze protected by a 30-second cooldown and written intention.
- **Dynamic Island + Unified Calibration** — Explicit finite state machine (`HIDDEN`, `COLLAPSED_PILL`, `EXPANDED_CARD`, `YIELDED`, `BLOCKED`) with 1.5s `AUTO` hysteresis between native Android `ProgressStyle` Live Updates and the touch-safe camera-cutout overlay. Calibration preview renders the exact same pill geometry and `>= 80%` coral accent as the live in-Reels overlay.
- **1-Tap Banking & UPI Pause** — Ships a **1-tap "Pause ReelPulse" Quick Settings tile** (`disableSelf()` without navigating through System Settings), a 30-second inactivity scope watchdog, and dynamically gated interactive-window inspection.
- **Zero-Network Editorial Exports** — Export local history to JSON/CSV or generate a shareable monochrome PNG monthly receipt completely offline via `FileProvider`.
- **Full Light & Dark Parity** — Borderless warm-paper (`#FAF9F7`) and deep OLED (`#09090B`) themes using `Inter` (`tnum`) with a single restrained coral accent (`#E5484D` / `#D9383E`) reserved strictly for caution, over-limit, and alert states.

---

## Architecture

```mermaid
flowchart LR
    IG["Instagram App"] -->|"Scoped events"| A11Y["ReelPulseAccessibilityService\n(30s watchdog)"]

    A11Y --> CLF["InstagramUiClassifier"]
    CLF --> DET["ReelDetectorStateMachine\n(Dwell + SHA-256 dedupe)"]
    DET --> REPO["DefaultReelRepository"]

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
1. **1-Tap Quick Settings Pause Tile:** Tap **Pause ReelPulse** in Quick Settings to immediately call `disableSelf()` and turn off Accessibility with one tap. ReelPulse posts a silent, dismissible notification to jump straight back to Accessibility Settings when you're done. Add the tile directly from **Settings → Tracking & Banking**.
2. **Reduced Surface Area:** Outside active Instagram sessions (and after a 30-second inactivity watchdog or screen-off), the service restores `packageNames = ["com.instagram.android"]`. `FLAG_RETRIEVE_INTERACTIVE_WINDOWS` is disabled by default whenever Notification Listener coexistence is active or Smart Yield is off.

### Other Common Questions

- **Does ReelPulse support Dual / Parallel Apps (cloned Instagram)?**  
  ReelPulse scopes specifically to `com.instagram.android` in the primary user profile. Cloned/work-profile instances run under a separate Android user ID and are not intercepted by the main Accessibility Service.
- **Does ReelPulse support Instagram Lite?**  
  No—Instagram Lite (`com.instagram.lite`) uses a different UI hierarchy and is intentionally outside the classifier scope.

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

- **Zero `INTERNET` permission** and **zero `PACKAGE_USAGE_STATS` permission** — enforced in CI on every push and pull request.
- **No backups** — `android:allowBackup="false"` plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **No stored content** — captions, usernames, and video URLs are never saved. See [PRIVACY.md](PRIVACY.md) for full details.

---

## Contributing & License

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

Licensed under the [MIT License](LICENSE) © 2026 Janak Anand Patel.
