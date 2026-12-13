# Indefi — UK ILR Absence Tracker

**Indefi** is an offline-first Android application for tracking international travel and UK **Indefinite Leave to Remain (ILR)** continuous residence compliance under the UKVI rolling 12-month 180-day absence rule.

All profiles, passport stamp photos, OCR parsing, and on-device Gemini Nano visual refinement run **locally on your device** — no personal travel data is uploaded to external servers.

## Features

- **Multi-Profile ILR Tracking**: Track multiple visa holders with arrival dates, visa routes (`Skilled Worker`, `Skilled Worker Dependant`, `Global Talent`, `Family / Spouse`, `Student`, etc.), target ILR dates, and earliest 28-day application windows.
- **UKVI Rolling 12-Month Compliance Engine**:
  - Counts **whole days** spent outside the UK (departure and return travel days excluded).
  - Computes exact rolling 12-month peak absences across calendar boundary transition dates, current 12-month rolling totals, and 180-day continuous residence clock resets.
  - Real-time compliance impact simulation while adding or editing trips.
- **On-Device Passport Stamp Scanner**:
  - CameraX capture (`Single Stamp` and `Full Page` modes, tap-to-focus, pinch zoom, flash) and Gallery photo import.
  - 5-pass offline scan pipeline (`StampScanEngine`): clean RGB ML Kit OCR → gentle contrast enhancement fallback → multi-rotation fallback (`90°/270°/180°`) → on-device Gemini Nano visual + OCR refinement (`ML Kit GenAI Prompt API`) → OCR/AI cross-check & suspicious-date verification.
  - Handles mechanical date-wheel spacing, diacritic OCR artifacts, single-character airport OCR noise, UK `IMMIGRATION OFFICER` entry stamps, and UK eGate returns without physical UK entry stamps.
  - **Re-scan Saved Stamps** re-analyzes saved stamp photos per profile with companion year healing and deduplication.
- **Review & Evidence Timeline**: Zoomable stamp photo viewer (pinch/pan/double-tap), low-confidence/suspicious-year warnings, interactive timeline rail, and UK residency gap indicators.
- **Export & Local Backup**:
  - Export absence history to **CSV** (with formula-injection neutralization) and **PDF** (`Origin`, `Destination`, `Return Port`, `Purpose`, `UKVI Whole Days`).
  - Export and restore full local JSON backups (`BackupManager`).
- **Home Screen Widget & Periodic Alerts**: Jetpack Glance widget (`ILRWidget`) and daily WorkManager compliance check (`ComplianceWorker`).

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin 2.2 |
| UI | Jetpack Compose (Material 3), Navigation Compose, Coil |
| Architecture | MVVM + Repository + Domain Services, Coroutines & StateFlow |
| Persistence | Room 2.7 (SQLite, schema v14), DataStore Preferences |
| Camera & On-Device AI | CameraX 1.5, ML Kit Text Recognition, ML Kit GenAI Prompt API (Gemini Nano) |
| Background & Widget | WorkManager, Jetpack Glance AppWidget |
| Build & Testing | AGP 9.4, KSP, JUnit 4, Robolectric, MockK, Coroutines Test |

## Project Structure

```text
app/src/main/java/com/jebil/ukilrtracker/
├── data/
│   ├── AppDatabase.kt          # Room database (v14) & migrations
│   ├── Converters.kt           # LocalDate, VisaType, list converters
│   ├── dao/                    # ProfileDao, TripEvidenceDao, AbsenceDao
│   ├── entity/                 # Profile, TripEvidence, Absence, Trip, VisaType
│   └── repository/             # ProfileRepository, TripRepository
├── domain/
│   ├── EligibilityService.kt   # UKVI rolling 12-month peak & ILR countdown
│   └── ReconciliationService.kt# Pairs raw stamp evidence into unified Absences
├── navigation/NavGraph.kt
├── ui/
│   ├── components/             # DatePickerField, VisaTypeDropdown, ZoomableImageDialog, LegalDisclaimer
│   ├── models/AbsenceUiModel.kt
│   ├── screens/                # MainScreen, ProfileDetailScreen, AddProfileScreen, AddTripScreen, CameraScreen, ReviewScansScreen
│   └── theme/                  # Material 3 color schemes, status colors, typography
├── util/
│   ├── StampScanEngine.kt      # 5-pass OCR + Gemini Nano scanning pipeline
│   ├── OcrParser.kt            # Date/port extraction, noise repair, OCR/AI reconciliation
│   ├── AiScanner.kt            # ML Kit GenAI Prompt API integration
│   ├── AirportData.kt          # Bundled IATA airport lookup (assets/airports.json)
│   ├── ExportUtils.kt          # CSV & PDF absence report generation
│   ├── BackupManager.kt        # Local JSON backup/restore
│   └── NotificationHelper.kt
├── viewmodel/                  # ProfileViewModel, TripViewModel, ViewModelFactory
├── widget/ILRWidget.kt         # Glance home-screen compliance widget
└── worker/ComplianceWorker.kt  # Periodic compliance alert worker
```

## Getting Started

### Requirements
- Android Studio (AGP 9.4 compatible)
- JDK 17+
- Android SDK `compileSdk = 37`, `minSdk = 31` (Android 12+), `targetSdk = 35`

### Build & Test

```bash
# Run all unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Run Android Lint
./gradlew :app:lintDebug
```

## Disclaimer

Indefi is a personal tracking aid and does **not** constitute legal or immigration advice. Always verify scanned stamp dates and absence totals against your original travel records and current UK Home Office / UKVI guidance before submitting an ILR application.
