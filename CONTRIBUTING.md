# Contributing to ReelPulse

Thanks for helping improve ReelPulse! Contributions that keep the app fast, private, offline, and true to [DESIGN.md](DESIGN.md) are warmly welcome.

## Project Architecture

```text
app/src/main/kotlin/com/reelpulse/app/
├── core/time/          # LogicalDayCalculator (custom reset hour, e.g., 04:00)
├── data/
│   ├── export/         # JSON, CSV, and editorial PNG monthly receipt exporters
│   ├── local/          # Room database, entities, and calendar/analytics DAOs
│   ├── preferences/    # Jetpack DataStore (UserPreferencesStore)
│   └── repository/     # DefaultReelRepository (adaptive taper, month/year aggregates)
├── di/                 # Hilt modules
├── domain/
│   ├── detector/       # ReelDetectorStateMachine (dwell threshold + session dedupe)
│   ├── model/          # QuotaSettings, DayDetail, MonthInsights, IslandCalibration
│   ├── quota/          # QuotaPolicyEngine (baseline, adaptive taper, fixed, snooze)
│   └── repository/     # ReelRepository interface
├── service/
│   ├── ReelPulseAccessibilityService.kt  # Instagram-scoped tracking & 30s watchdog
│   ├── InstagramUiClassifier.kt          # Reels vs Feed vs Stories vs DM classifier
│   ├── IslandStateMachine.kt             # FSM + 1.5s AUTO backend hysteresis
│   ├── AccessibilityOverlayController.kt # Touch-safe cutout pill, card & blocker
│   ├── LiveUpdateIslandPublisher.kt      # Native ProgressStyle Live Updates
│   ├── CutoutGeometryResolver.kt         # DisplayCutout + calibration offsets
│   ├── DynamicIslandConflictDetector.kt  # Yielding to calls/timers/media alerts
│   ├── BankingPauseTileService.kt        # 1-tap Quick Settings disableSelf() tile
│   └── UsageStatsInstagramTracker.kt     # Optional banking-safe Lite Mode engine
└── ui/
    ├── components/     # FlatComponents, PrecisionRulerScrubber
    ├── history/        # Month calendar rings, Year 365-day matrix + 3×4 rings
    ├── home/           # Pure borderless Today view
    ├── main/           # ReelPulseViewModel
    ├── onboarding/     # SetupGuideBottomSheet & MindfulSnoozeSheet
    ├── settings/       # Limits & Settings + IslandCalibrationSheet
    └── theme/          # Monochrome + single coral accent tokens & Inter font
```

Debug-only test harnesses (`ReelEventSimulator`, `CalendarHistorySeeder`, and their broadcast receivers) live exclusively in `app/src/debug/` and are never compiled into release builds.

## Development Setup

1. Install **JDK 17** and **Android SDK 36**.
2. Clone the repository and open it in Android Studio (or build from CLI):
   ```bash
   ./gradlew testDebugUnitTest lintDebug assembleDebug
   ```
3. **Hard rule:** Never add `android.permission.INTERNET`, analytics SDKs, or cloud backup overrides.

## Automated QA & Waydroid Workflow

Run these verification checks before opening a pull request:

1. **Unit & Robolectric tests**:
   ```bash
   ./gradlew testDebugUnitTest
   ```
2. **Static analysis**:
   ```bash
   ./gradlew lintDebug
   ```
3. **Connected Compose UI tests on Waydroid**:
   ```bash
   ./gradlew connectedDebugAndroidTest
   ```
4. **Monkey stress test (500 events, zero crashes/ANRs)**:
   ```bash
   adb shell logcat -c
   adb shell monkey -p com.reelpulse.app --pct-syskeys 0 --pct-appswitch 0 -v 500
   adb shell logcat -d | grep -iE "FATAL EXCEPTION|ANR in com\.reelpulse"
   ```
5. **Debug-only ADB simulator** (excluded from release builds):
   - Seed 60 days of history across two months:
     ```bash
     adb shell am broadcast -a com.reelpulse.app.DEBUG_SEED_HISTORY \
       -n com.reelpulse.app/.debug.CalendarHistorySeederReceiver \
       --ei days 60 --ei limit 25
     ```
   - Preview island / blocker states (`COLLAPSED_PILL`, `EXPANDED_CARD`, `YIELDED`, `BLOCKED`, `CLEAR_PREVIEW`):
     ```bash
     adb shell am broadcast -a com.reelpulse.app.DEBUG_SIMULATE_REEL \
       -n com.reelpulse.app/.debug.ReelEventSimulatorReceiver \
       --es scenario BLOCKED
     ```

## Updating `InstagramUiClassifier` When Instagram Changes Layout

Instagram periodically renames obfuscated view IDs or alters its Reels tab hierarchy. To fix detection safely:

1. Enable **Settings → Opt-in diagnostic log** and reproduce the miss or false positive.
2. Dump the anonymized node hierarchy structure (do **not** attach captions, usernames, or screenshots of personal DMs to public issues).
3. Update `InstagramUiClassifier.kt`:
   - Prefer **structural signals** (full-screen vertical pager + right-side engagement stack + absence of top Stories progress strip) alongside known resource IDs.
   - Verify Home Feed and DM chat `RecyclerView` screens are **never** misclassified as Reels.
4. Add a regression fixture test in `app/src/test/kotlin/com/reelpulse/app/service/InstagramUiClassifierTest.kt`.
5. Keep `app/proguard-rules.pro` and `DESIGN.md` consistent with any new routes or UI components.

## Pull Request Checklist

- [ ] `./gradlew testDebugUnitTest` passes 100%
- [ ] `./gradlew lintDebug` passes with 0 errors
- [ ] `./gradlew compileReleaseKotlin` succeeds (no debug-only leaks)
- [ ] UI changes strictly follow [DESIGN.md](DESIGN.md) (borderless editorial, `0.5dp` hairlines, monochrome + single coral accent, `Inter` font, Light & Dark parity)
- [ ] No `build/`, `*.jks`, `*.keystore`, or `local.properties` files committed
