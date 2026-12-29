# Privacy Policy

ReelPulse is built with a strict, verifiable **100% local, zero-network** design.

## Zero Network Access
- ReelPulse does **not** declare `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, or any background sync permission in `AndroidManifest.xml`.
- It contains **zero** analytics SDKs, crash-reporting SDKs, advertising libraries, or remote endpoints.
- Nothing ever leaves your device unless *you* explicitly tap **Export JSON**, **Export CSV**, or **Share monthly receipt** and choose a destination in the Android share sheet.

## Local Storage Only
- All Reel counts, session timestamps, dwell durations, daily quota snapshots, and preferences are stored locally in:
  - Room SQLite database (`reel_events`, `reel_sessions`, `daily_quota_snapshots`)
  - Jetpack DataStore (`reelpulse_prefs`)
- `android:allowBackup="false"` is set in `AndroidManifest.xml`, and `backup_rules.xml` / `data_extraction_rules.xml` explicitly exclude databases, shared preferences, and DataStore files from Android cloud backup and device-to-device transfer.
- You can export or permanently wipe all local history at any time from **Settings → Data**.

## Content Handling & Deduplication
- **No captions, usernames, video URLs, media frames, or messages are ever saved to disk or logged.**
- While you browse Instagram Reels, ReelPulse derives a **transient in-memory SHA-256 fingerprint** from structural UI cues strictly to avoid double-counting back-scrolls within the same active session. That fingerprint is discarded when the session ends.
- The optional **Diagnostic Log** (off by default) stores only a bounded ring buffer of the last 50 state transitions (e.g., `CLASSIFY_HIT`, `DWELL_COMMIT`, `SESSION_END`) with zero screen text, usernames, or captions.

## Tracking Modes Explained

| Permission / Service | Mode | Purpose |
|---|---|---|
| **Accessibility Service** (`com.instagram.android` scoped) | **Precision Mode** (default) | Detects active Instagram Reels playback, tracks dwell duration, renders the cutout pill / Dynamic Island, and blocks Reels (not DMs or Feed) when your daily cap is reached. |
| **Usage Access** (`PACKAGE_USAGE_STATS`) | **Lite Mode** (optional, banking-safe) | Queries `UsageStatsManager.queryEvents(...)` only on app open / resume to estimate daily Instagram session time without enabling any Accessibility Service. Never requested unless you explicitly switch to Lite Mode. |
| **Notifications / Live Updates** (`POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`) | Optional | Displays native Android promoted Live Update chips while Reels is active and optional silent reminders to re-enable tracking after pausing for banking/UPI apps. |
| **Notification Listener** (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Optional | Allows the Dynamic Island to yield cleanly when external calls, timers, or media Live Alerts are active—without requesting broad interactive window inspection. |

## Contact & Verification
Because ReelPulse is open source under the MIT License, every claim in this document can be verified directly in [AndroidManifest.xml](app/src/main/AndroidManifest.xml), [backup_rules.xml](app/src/main/res/xml/backup_rules.xml), and [data_extraction_rules.xml](app/src/main/res/xml/data_extraction_rules.xml). CI also fails automatically if `android.permission.INTERNET` is ever introduced.
