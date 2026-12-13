# Indefi — Architecture & Technical Documentation

## 1. Data Model (Room v14)

Indefi separates raw scanned/manual travel evidence from reconciled trip absences:

- **`Profile`** (`profiles`): Individual visa holder metadata (`name`, `dateOfArrival`, `passportNumber`, `nationality`, `dateOfBirth`, `visaType`).
- **`TripEvidence`** (`trip_evidence`): Atomic evidence records (`date`, `location`, `type` = `ARRIVAL`/`DEPARTURE`/`UNKNOWN`, `source` = `SCAN`/`MANUAL`/`RECOVERED`, optional `imagePath` in internal `files/stamps/`, optional `purpose`).
- **`Absence`** (`absences`): Reconciled UK absence intervals computed deterministically from `TripEvidence` (`departureDate`, `departurePort`, `overseasDest`, `returnDate`, `returnPort`, `overseasOrigin`, `intermediateStops`, `evidenceIds`, `isOngoing`, `isPartial`, `purpose`).
- **`Trip`** (domain model): Export/calculation projection mapped via `Absence.toTrip()` exposing `origin`, `destination`, `returnPort`, `purpose`, and `ukviAbsentDays`.

## 2. Stamp Scanning Pipeline (`StampScanEngine`)

`StampScanEngine.analyzeBitmap(...)` processes captured or imported stamp photos across 5 passes:

1. **Pass 1 — Clean RGB OCR (`0°`)**: Runs ML Kit Text Recognition on the natural image first so contrast filters cannot thicken ink blots into misread digits. In `Single Stamp` mode, outer-margin blocks are filtered out when the center block already yields a date.
2. **Pass 2 — Contrast Fallback**: Runs gentle grayscale contrast enhancement (`1.32f`) only when Pass 1 finds no dates or only suspicious dates.
3. **Pass 3 — Rotation Fallback**: Checks `90°`, `270°`, and `180°` rotations for sideways or upside-down stamps.
4. **Pass 4 — On-Device Gemini Nano Refinement (`AiScanner`)**: Sends a scaled bitmap (`maxDim = 1024`) plus normalized OCR text (`OcrParser.normalizeOcrDateNoise`) to ML Kit GenAI Prompt API (`temperature = 0.1f`, `topK = 1`) when available.
5. **Pass 5 — Reconciliation (`OcrParser.reconcileScanResults`)**:
   - Enforces single-stamp selection in `Single Stamp` mode to drop adjacent border stamps.
   - Flags suspicious dates (future, >10 years old, or >7 days before `profileArrivalDate`) with low confidence (`0.4f`) or substitutes a matching plausible OCR date.
   - Preserves exact plausible OCR years over drifted AI years and verified printed OCR airports over unsupported capital-city guesses.

## 3. Evidence Reconciliation (`ReconciliationService`)

`ReconciliationService.reconcile(profileId, evidenceList, profileArrivalDate)` converts chronological `TripEvidence` into `Absence` records:

- Deduplicates exact same-day/same-port/same-type records while keeping distinct same-day transit legs.
- Ignores non-manual stamps strictly before `profileArrivalDate.minusDays(1)` so pre-residency passport stamps do not merge into the initial UK arrival.
- Orders same-day events cleanly (including multi-stop overseas transit departures before arrivals).
- Infers UK return dates from overseas departure stamps when no physical UK entry stamp is present (UK eGates / eVisas), while protecting against merging separate trips across years.
- Filters out 0-day initial arrival / same-day non-absences unless manually entered or ongoing.

## 4. Companion Year Healing (`TripRepository`)

During `saveScansBatch`, `correlateAndSaveScan`, and `reprocessEvidence`, any non-manual stamp still flagged as suspicious (`isSuspiciousStampDate`) is checked against plausible companion stamps:

- UK arrival/departure stamps are healed against uniquely unmatched complementary overseas stamps within 0–1 days.
- Overseas arrival/departure stamps are healed against uniquely orphaned companion overseas trips (0–180 days, no intervening stamps or overlapping closed absences, preferring same-port matches).

## 5. UKVI Eligibility Calculation (`EligibilityService`)

- **Whole Days Outside UK**: `maxOf(0, ChronoUnit.DAYS.between(startDate, endDate) - 1)` — departure and return dates do not count as absences.
- **Exact Rolling 12-Month Peak**: Merges overlapping absence ranges and evaluates calendar 12-month windows (`windowStart` to `windowStart.plusMonths(12).minusDays(1)`) across all exact boundary transition dates.
- **Clock Reset**: A single post-arrival absence exceeding 180 whole days resets the 5-year qualifying clock to the return date of that trip.
- **ILR Milestones**: Computes `targetIlrDate` (`effectiveArrivalDate + visaType.yearsToILR`) and `earliestApplicationDate` (`targetIlrDate - 28 days`).

## 6. Exports & Backups

- **CSV (`ExportUtils.buildCsvContent`)**: Exports `Start Date, End Date, Origin, Destination, Return Port, Purpose, UKVI Whole Days Outside` with RFC-4180 quoting and spreadsheet formula-injection neutralization (`=`, `+`, `-`, `@`).
- **PDF (`ExportUtils.exportTripsToPdf`)**: Generates paginated A4 reports with width-aware column ellipsizing and `FileProvider` sharing.
- **Backup (`BackupManager`)**: Serializes/deserializes profiles, evidence, and absences to/from JSON with atomic Room replacement.
