# Indefi (Travel Tracker for ILR)

## Overview
**Indefi** (Internal package: `com.jebil.ukilrtracker`) is a specialized Android application designed to help individuals track their travel history for immigration purposes, specifically for the UK Indefinite Leave to Remain (ILR) application. It allows users to manage multiple profiles, log trips, and automatically extract trip data from passport stamps using AI-powered OCR.

## Core Features
- **Profile Management**: Support for multiple individual profiles, each with its own arrival date, nationality, and visa type.
- **Trip Logging**: Detailed logging of international trips, including start and end dates, origins, destinations, and purpose.
- **Enhanced AI-Powered Scanner**: Integrated camera and AI (ML Kit + GenAI) to scan passport stamps. 
    - **Intelligent OCR**: Heuristic-based parsing of dates and locations with error correction for common OCR mistakes.
    - **On-Device GenAI**: Uses Google Gemini to refine OCR results, expand airport codes, and determine trip direction based on stamp context (e.g., stamp shapes and specific legal phrases).
- **ILR Eligibility Calculation**: Precise tracking of days spent outside the UK to ensure compliance with ILR requirements (180 days in any rolling 12-month period).
- **Data Export & Backup**: Functionality to backup data and export travel history for official applications.
- **Compliance Simulation**: Real-time impact analysis of new trips on ILR eligibility before saving.

## Technology Stack
- **Language**: Kotlin
- **UI Framework**: Jetpack Compose (Modern, declarative UI)
- **Architecture**: MVVM with Repository and Service patterns.
- **Database**: Room (SQLite-based persistent local storage)
- **Navigation**: Jetpack Compose Navigation
- **AI/ML**: 
    - Google ML Kit Text Recognition (for raw OCR)
    - Google GenAI (Gemini on-device) for refining and parsing OCR data.
- **Camera**: CameraX for document scanning.
- **Asynchronous Processing**: Kotlin Coroutines and StateFlow.

## Project Structure
- `com.jebil.ukilrtracker`
    - `data/`:
        - `entity/`: Data models for `Profile`, `Trip`, and `VisaType` (enum).
        - `dao/`: Room Data Access Objects for database operations.
        - `repository/`: Repository layer for abstracting data sources (`ProfileRepository`, `TripRepository`).
        - `AppDatabase.kt`: Room database configuration.
        - `Converters.kt`: Type converters for `LocalDate` and other non-standard types.
    - `domain/`:
        - `EligibilityService.kt`: Core business logic for ILR compliance and rolling window calculations.
    - `ui/`:
        - `screens/`: Individual screen composables (Main, Profile Detail, Add Trip, Camera, Review Scans).
        - `components/`: Reusable UI components like `DatePickerField`, `VisaTypeDropdown`, and `LegalDisclaimer`.
        - `theme/`: Material 3 theme definitions.
    - `viewmodel/`:
        - `ProfileViewModel.kt`: Handles profile-related state and interactions.
        - `TripViewModel.kt`: Handles trip-related logic, compliance status, and AI scan processing.
        - `ViewModelFactory.kt`: Manual Dependency Injection for ViewModels.
    - `navigation/`:
        - `NavGraph.kt`: Defines the app's navigation structure and routes.
    - `util/`:
        - `AiScanner.kt`: Interface with Google GenAI for stamp parsing.
        - `OcrParser.kt`: Handles raw text extraction from images with advanced heuristics.
        - `BackupManager.kt` & `ExportUtils.kt`: Data management utilities.
        - `PreferencesManager.kt`: Shared preferences for simple settings.

## Key Workflows
1. **Adding a Profile**: Users enter their initial arrival date and visa type. The app uses `VisaType` to determine the years required for ILR.
2. **Recording a Trip**:
    - **Manual**: Users enter trip details via `AddTripScreen`. The screen shows a "Compliance Impact" preview.
    - **AI Scan**: Users use the `CameraScreen` to scan a passport stamp. The `AiScanner` processes the image, identifies it as an ARRIVAL or DEPARTURE, and extracts the date and location. Multiple stamps can be reviewed in `ReviewScansScreen`.
3. **Tracking Progress**: The `ProfileDetailScreen` lists all trips and shows the current compliance status, total days in the UK, and peak absences in any rolling 12-month period.

## Development & Build
- **Min SDK**: 31 (Android 12)
- **Target SDK**: 35 (Android 15)
- **Gradle**: Kotlin DSL
- **Build Features**: Compose enabled, KSP for Room.

## Privacy & Legal
The app includes a `LegalDisclaimer` component, emphasizing that all data is stored locally on the device and is for personal tracking purposes. Accuracy of AI-extracted data should always be verified by the user.
