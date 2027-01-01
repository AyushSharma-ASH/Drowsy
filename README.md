# Drowsy

A native Android (Java) goal-driven short-form video tracker, reactive virtual pet companion, binge-velocity detector, and proof-of-task blocker for **Instagram Reels** and **YouTube Shorts**.

Repository: `AyushSharma-AS/Drowsy`

## Features

- **Multi-Platform Short-Form Tracking** (`ReelsCounterService`)
  - Monitors **Instagram Reels** (`com.instagram.android`) and **YouTube Shorts** (`com.google.android.youtube`) via Android's `AccessibilityService`.
  - Strict mutual-exclusion Instagram Reels detection to avoid false positives on the Home Feed, DMs, Stories, or Search.
  - Persistent single-attach frosted-glass floating overlay pill (`SYSTEM_ALERT_WINDOW`) with `550ms` hide debounce, `1500ms` swipe cooldown, and a session dismiss button (`✕`).
  - Global Master ON/OFF toggle (`app_enabled`) to pause tracking and overlays without disabling Accessibility permissions.
- **Reactive Virtual Pet Companions & Dynamic Theming** (`PetView`, `PetThemeManager`)
  - Three custom-drawn companions (**NYX**, **BUD**, **NEO**) reacting across 5 escalating tiers (`0–20%`, `21–50%`, `51–75%`, `76–99%`, `100%+`).
  - Live per-pet frosted-glass theming across onboarding, dashboard, insights, settings, and overlays without restarting the app.
- **Goal-Driven Accountability & Proof-of-Task Blocker** (`GuiltMessageEngine`, `MainActivity`)
  - First-run 4-step frosted-glass onboarding (`OnboardingActivity`).
  - Custom personal goal + daily limit (`5–400`, default `30`) synced bidirectionally between slider and numeric input.
  - `REELS_ONLY` and `FULL_APP` block modes with optional pre-entry Mindful Pause.
  - Rolling 90-second binge-velocity detector (`>= 6` swipes) and goal-tailored sarcastic guilt nudges every `+3` swipes past the daily limit.
  - Proof-of-task gatekeeper (task notes + optional gallery/camera photo) that unlocks a **customizable extra bonus window** (`1–60` min, default `15` min).
  - During bonus mode, the pet resets to Tier 1 and escalates by elapsed bonus time while showing a live `MM:SS` countdown and continuing to count swipes.
- **Insights & Shareable Focus Card** (`WeeklyBarChartView`, `ShareCardHelper`)
  - 7-day stacked Reels vs. Shorts chart, estimated time spent, reclaimed time, and clean streak tracking.
  - Generates a shareable PNG summary card via `FileProvider`.

## Tech Stack

- **Language:** Java (source/target 17)
- **SDK:** `minSdk 26`, `targetSdk 34`, `compileSdk 34`
- **Package ID:** `com.reelpulse.app`
- **Dependencies:** Standard AndroidX & Material only (`appcompat:1.7.0`, `core:1.13.1`, `material:1.12.0`)

## Project Structure

```text
app/src/main/java/com/reelpulse/app/
├── GuiltMessageEngine.java    # Goal-tailored sarcastic nudges & proof tasks
├── MainActivity.java          # Dashboard, Insights, Settings, Lock & Proof dialogs
├── OnboardingActivity.java    # First-launch 4-step setup flow
├── OverlayController.java     # Floating glass pill & popup cards
├── PetState.java              # 5-tier pet reaction state model
├── PetThemeManager.java       # Dynamic per-pet color palettes & glass styling
├── PetType.java               # NYX, BUD, NEO definitions
├── PetView.java               # Custom Canvas-drawn virtual pet view
├── ReelStatsManager.java      # SharedPreferences persistence, history & bonus timer
├── ReelsCounterService.java   # AccessibilityService tracking & blocking logic
├── ShareCardHelper.java       # Shareable daily focus PNG card generator
└── WeeklyBarChartView.java    # 7-day stacked Reels vs. Shorts chart view
```

## Build & Run

1. Open the project in Android Studio, or build from the command line with JDK 17+ and Android SDK 34 installed:
   ```powershell
   .\gradlew.bat assembleDebug
   ```
   (On macOS/Linux: `./gradlew assembleDebug`)
2. Install the generated APK from `app/build/outputs/apk/debug/app-debug.apk`.
3. Complete the onboarding flow and enable:
   - **Display over other apps** (`SYSTEM_ALERT_WINDOW`)
   - **Accessibility Service** for **Drowsy**

## Notes

- All tracking data, goals, preferences, and daily history are stored locally on-device in `SharedPreferences`.
- No third-party analytics, ads, or external network backends are used.
