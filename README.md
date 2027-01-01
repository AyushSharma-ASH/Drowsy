<div align="center">

<img src="app/src/main/res/drawable/drowsy_icon.png" alt="Drowsy Logo" width="120" />

# Drowsy

**A native Android (Java) goal-driven short-form video tracker, reactive virtual pet companion, binge-velocity detector, and proof-of-task blocker for Instagram Reels and YouTube Shorts.**

[![Platform](https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Language-Java%2017-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://www.java.com)
[![Gradle](https://img.shields.io/badge/Gradle-8.13-02303A?style=for-the-badge&logo=gradle&logoColor=white)](https://gradle.org)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

[Download v1.0.0 APK](https://github.com/AyushSharma-ASH/Drowsy/releases/tag/v1.0.0) · [Report a Bug](https://github.com/AyushSharma-ASH/Drowsy/issues)

</div>

---

## Screenshots

<p align="center">
  <img src="screenshots/dashboard.webp" alt="Drowsy Dashboard" width="21%" />
  <img src="screenshots/watch_check.jpg" alt="Watch Check Overlay & Floating Pill" width="21%" />
  <img src="screenshots/proof_gate.webp" alt="Goal Task & Proof Gate" width="21%" />
  <img src="screenshots/insights.webp" alt="7-Day Insights" width="21%" />
</p>

<p align="center">
  <em>Dashboard · Live Overlay & Watch Check · Proof-of-Task Gate · 7-Day Insights</em>
</p>

---

## Features

- **Multi-Platform Short-Form Tracking** (`ReelsCounterService`)
  - Monitors **Instagram Reels** (`com.instagram.android`) and **YouTube Shorts** (`com.google.android.youtube`) via Android's `AccessibilityService`.
  - Strict mutual-exclusion Instagram Reels detection to avoid false positives on the Home Feed, DMs, Stories, or Search.
  - Persistent single-attach frosted-glass floating overlay pill (`SYSTEM_ALERT_WINDOW`) with `550ms` hide debounce, `1500ms` swipe cooldown, and a session dismiss button (`✕`).
  - Global Master ON/OFF toggle (`app_enabled`) to pause tracking and overlays without disabling Accessibility permissions.

- **Reactive Virtual Pet Companions & Dynamic Theming** (`PetView`, `PetThemeManager`)
  - Three custom Canvas-drawn companions reacting across 5 escalating tiers (`0–20%`, `21–50%`, `51–75%`, `76–99%`, `100%+`):

| Companion | Archetype | Palette |
| :--- | :--- | :--- |
| **NYX** | Void Cat Sprite | Midnight Indigo & Warm Amber |
| **BUD** | Moss Guardian | Sage & Forest Green |
| **NEO** | Cyber-Byte Droid | Deep Slate & Electric Cyan |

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

---

## Tech Stack

- **Language:** Java (source/target 17)
- **SDK:** `minSdk 26`, `targetSdk 34`, `compileSdk 34`
- **Package ID:** `com.reelpulse.app`
- **Dependencies:** Standard AndroidX & Material only (`appcompat:1.7.0`, `core:1.13.1`, `material:1.12.0`)

---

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