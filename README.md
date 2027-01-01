<div align="center">

<img src="app/src/main/res/drawable/drowsy_icon.png" alt="Drowsy Logo" width="120" />

# Drowsy

**A goal-driven Instagram Reels & YouTube Shorts tracker and blocker powered by reactive virtual companions.**

[![Platform](https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Language-Java-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://www.java.com)
[![Gradle](https://img.shields.io/badge/Gradle-8.13-02303A?style=for-the-badge&logo=gradle&logoColor=white)](https://gradle.org)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## Why Drowsy?

Most screen-time blockers use static timers that are easy to ignore. **Drowsy** replaces passive limits with an active, floating glassmorphic overlay and reactive virtual companions (**NYX**, **BUD**, and **NEO**) that respond in real time to your scrolling velocity, daily quota, and personal goals—unlocking customizable bonus time only after proof of a real-world task.

---

## Key Features

- **Cross-Platform Short-Form Tracking** — Detects **Instagram Reels** and **YouTube Shorts** in real time using Android `AccessibilityService` with `WindowManager` overlays (`SYSTEM_ALERT_WINDOW`).
- **Anti-Flicker Overlay Engine** — Debounced hide/show state handling (`400ms–600ms`) keeps the floating pill steady across tab switches, player controls, and app transitions.
- **Reactive Virtual Companions & Dynamic Theming** — Switch between 3 companions, each dynamically theming the app dashboard, overlays, and popups across 5 reaction tiers:

| Companion | Theme Palette | Personality |
| :--- | :--- | :--- |
| **NYX** | Midnight Indigo & Warm Amber | Calm night-owl accountability |
| **BUD** | Moss Guardian & Sage Green | Grounded sprout companion |
| **NEO** | Cyber-Byte Droid & Electric Cyan | Sharp, futuristic nudges |

- **Discrete-Time Behavioral Engine**
  - `1500ms` swipe debounce to prevent double-counting.
  - `90-second` sliding-window binge-velocity detector ($\vert{}\mathcal{W}\vert{} \ge 6$ swipes triggers an alert) running in **$O(1)$ amortized time** per event.
  - 5-state finite-state machine: `IDLE` → `TRACKING` → `BINGE_ALERT` → `BLOCKED` → `BONUS_WINDOW`.
- **Proof-of-Task Unlock & Customizable Bonus Timer** — Complete a task to unlock extra scroll time (default **15 min**, configurable **1–60 min**) with a live `MM:SS` countdown, continued swipe tracking, and automatic pet mood reset that escalates as elapsed bonus time runs out.
- **Flexible Controls** — Daily limit cap from **5 to 400**, master ON/OFF switch, onboarding flow, and overlay close (`✕`) button.

---

## Tech Stack

- **Language:** Java
- **Platform:** Native Android (`minSdk 26`, `targetSdk 34`)
- **Core APIs:** `AccessibilityService`, `WindowManager` (`TYPE_APPLICATION_OVERLAY`), `SharedPreferences`
- **Build System:** Gradle `8.13`

---

## Project Structure

```text
app/src/main/java/com/reelpulse/app/
├── MainActivity.java            # Dashboard, limit & bonus settings, pet selector
├── OnboardingActivity.java      # First-run setup & goal onboarding
├── ReelsCounterService.java     # Core AccessibilityService, debounce & state engine
├── OverlayController.java       # Floating pill, mindful pause & block popups
├── PetThemeManager.java         # Dynamic per-pet color theming
├── PetView.java / PetState.java # Reactive companion rendering & tier logic
├── GuiltMessageEngine.java      # Goal-tailored accountability nudges
├── ReelStatsManager.java        # Daily/weekly stats persistence
└── WeeklyBarChartView.java      # Custom usage bar chart
