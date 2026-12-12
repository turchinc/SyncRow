# SyncRow Development Status

This document provides a detailed checklist of the project's status, broken down by feature phase and architectural layer.

---

## Phase 1: The "Just Row" MVP (COMPLETE)

### 1. System Architecture
- [x] **Hardware Abstraction Layer (HAL)**
  - [x] Define `IRowingMachine` interface.
  - [x] Define `RowerMetrics` data class.
  - [x] ~~Implement temporary `MockRower` for UI testing.~~ (Removed: Production hardware only)
  - [x] Implement `FtmsRowingMachine` (Skandika Styrke II compatible).
  - [x] Implement `BleHeartRateMonitor`.
- [x] **Storage & Profile Layer**
  - [x] Define Room DB Schema (`UserTable`, `WorkoutTable`, `MetricPointTable`).
  - [x] Implement DAOs for data access.
  - [x] Auto-recording of per-second metrics to DB.
- [x] **Integration Layer**
  - [x] Implement `TcxExporter` for file sharing via Android FileProvider.

### 2. UI Layer (Jetpack Compose)
- [x] **Navigation & Shell**
  - [x] Implement NavGraph for screen transitions.
  - [x] Create Home Screen with action buttons.
- [x] **ViewModel**
  - [x] Create `WorkoutViewModel`.
  - [x] Implement `DataSmoother` for Power, Pace, and Heart Rate (filtering 0s).
  - [x] Session state logic (Idle, Rowing, Paused).
- [x] **Hardware Discovery**
  - [x] Real-time BLE scanning for FTMS and HRM.
  - [x] Device filtering (Rower vs HRM) and selection logic.
  - [x] Persistent device selection per user profile.
- [x] **Workout Screen**
  - [x] High-contrast real-time metric display.
  - [x] Orientation-aware responsive layout (Portrait/Landscape).
  - [x] Persistent Heart Rate display (pre and post workout).
- [x] **User Management**
  - [x] Profile Switcher UI.
  - [x] Support for multiple user profiles.
  - [x] Per-user language preferences (EN, FR, DE, ES, IT).

---

## Phase 2: User Personalization & Strava Sync (COMPLETE)

### 1. Activity History
- [x] **Workout History List**
  - [x] List past workouts from DB with summary cards.
  - [x] Long-press to delete (Selection mode).
  - [x] Visual indicators for Strava sync status.
- [x] **Workout Detail View**
  - [x] Full summary statistics.
  - [x] TCX Export trigger.
  - [x] Manual/Re-sync to Strava.

### 2. Platform Integration
- [x] **Strava OAuth2 Flow**
  - [x] Custom URI scheme (`syncrow://strava-auth`) for clean redirects.
  - [x] Token persistence and auto-refresh logic.
  - [x] Disconnect functionality in Profile.
- [x] **Activity Upload**
  - [x] Upload workouts as `VirtualRow` (sport_type).
  - [x] Include Power (Watts), Cadence (SPM), and Heart Rate data.
  - [x] Server-side de-duplication handling (409 Conflict).

### 3. Presence
- [x] **Project Homepage**
  - [x] Modern single-page landing at `web/public`.
  - [x] Optimized for Firebase Hosting.
  - [x] Overhauled to be user-centric with screenshot carousel.
  - [x] All locales (`fr`, `de`, `es`, `it`) synchronized with new design.

---

## Phase 3: Workout and Training Features (IN PROGRESS)

- [x] **Release v0.8 Preparation**
  - [x] Configured GitHub CI/CD for automated APK releases.
  - [x] Secured Strava API secrets via environment variables.
  - [x] Updated versioning to 0.8.
  - [x] Aligned build configuration with BSL 1.1 license requirements.
- [x] **Training Module**
  - [x] Full CRUD Training Plan Editor (Create, Edit, Copy, Delete).
  - [x] Interval design using Blocks and Segments (Time/Distance).
  - [x] Multi-target support (SPM, Watts, Pace, HR).
  - [x] Seeded 5 pre-defined training sessions on first launch.
  - [x] Added Sort & Filter options to plan list (including by duration).
  - [x] Preferences for sorting and filtering are saved.
  - [x] Fully localized UI in all supported languages.
- [x] **Recovery release v0.9.6**
  - [x] Deleting a plan archives a full snapshot locally (DB v16, `archived_training_plans`) instead of losing it; restore never re-imports archived cloud plans (tombstone), and changed cloud versions are archived rather than re-imported.
  - [x] "Recently removed plans" dialog restores archived plans.
  - [x] "Remove duplicate plans" cleanup; delete profile; per-profile Google identity with linked-account display.
  - Known gap: tombstones are local only; cloud copies remain while production Firestore rules are read-only.
- [x] **Real-time Coaching**
  - [x] New "Do Workout" dashboard for executing training plans.
  - [x] Visual indicators for current and upcoming segment targets.
  - [x] Segment countdown timers (Time/Distance) and overall progress.
  - [x] Audible cues (beeps and TTS) for countdowns and segment changes.
  - [x] Automatic split generation for each completed segment.
- [x] **Usability improvements**
  - [x] implement light and dark modes
  - [x] add profile setting "auto-save to strava"
- [x] **Cloud Backup & Sync**
  - [x] Firebase/Firestore integration for cloud storage
  - [x] European data residency (europe-west3)
  - [x] Anonymous authentication for device-only backup
  - [x] Google Sign-In for cross-device sync
  - [x] Automatic profile and workout sync
  - [x] Training plan cloud backup
  - [x] Security rules enforcing user data privacy
  - [x] Safe schema versioning with `syncVersion` field
  - [x] Graceful restore with default values for older schemas
  
- [ ] **Advanced Analysis**
- [ ] when a workout is saved, and it was associated with a training, the association should be retained so that we can later implement our "personal best" and "training ghost" feature.
  - [ ] Personal Bests tracking (`personal_bests` table).
  - [ ] Row against "ghosts" from workout history.
- [ ] Additional training log integrations
  - [ ] Google fit integration see `docs/Google-fit.md
  - [ ] Garmin Connect integration
## Cloud identity and deletion (v0.9.6, released on GitHub)
- Profile delete (local, with JSON backup) and per-profile Google identity: a profile never syncs under another profile's login; restore always runs before upload.
- Profile editor shows the linked Google account and Strava athlete (local only).
- Client-side cloud account deletion (Spark plan, no Cloud Functions): workouts, plans, user doc, then the Firebase user, with Google re-authentication.
- Firestore rules: read own data, delete own users/{uid}/**, no client create/update.
- Web deletion page and privacy policy are live on Firebase Hosting: https://syncrow.ing/delete-account.html and https://syncrow.ing/privacy.html
- v0.9.6 still ships Firebase Analytics and Firebase App Check (Play Integrity); no advertising SDKs. v0.9.7 candidate (versionCode 21): Analytics is opt-in, collection disabled in the manifest (ad ID, SSAID, personalization off), enabled only after consent; custom event `device_selected` (device_type, model name, app_version) only; unit-tested gating (`AnalyticsConsentTest`). Not published on Google Play (AAB job disabled).
- **Safe cloud-write policy deployed** (ruleset `22cbabd9-95a6-4487-9003-07c40c5b3956`, rollback `7476c25b-5f9f-4369-a439-5fea9f377da4`): own `users/{uid}/**` only, validated fields and size caps; emulator-tested (37 checks) and verified against production with a disposable user. Works with the shipped v0.9.x client; cloud backup is active again.
- Open: end-to-end web deletion test with a disposable account.
