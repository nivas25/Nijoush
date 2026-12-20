<div align="center">

<img src="docs/assets/nijoush_logo.png" alt="Nijoush swan" width="220" />

# NIJOUSH

**Catch a hidden drug clash at the moment a doctor prescribes, on an Android phone that does not need the ward Wi-Fi.**

<p>
  <img src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=flat-square" alt="Kotlin 2.4" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-2025.05-4285F4?style=flat-square" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/LiteRT--LM-Gemma%204%20E2B-9ACAC6?style=flat-square" alt="LiteRT-LM Gemma 4" />
  <img src="https://img.shields.io/badge/Offline--first-on%20device-2B5C58?style=flat-square" alt="Offline-first" />
  <img src="https://img.shields.io/badge/NABH-6th%20Edition-0D0F12?style=flat-square" alt="NABH 6th Edition" />
  <img src="https://img.shields.io/badge/Release-v1.0.0-B28B6A?style=flat-square" alt="Release v1.0.0" />
</p>

<p>
  <a href="#1-executive-summary--the-core-bridge">Summary</a> &nbsp;·&nbsp;
  <a href="#2-clinical-problem--indian-healthcare-context">Problem</a> &nbsp;·&nbsp;
  <a href="#3-end-to-end-5-step-clinical-workflow">Workflow</a> &nbsp;·&nbsp;
  <a href="#4-system-architecture">Architecture</a> &nbsp;·&nbsp;
  <a href="#5-doctor-voice-mode--the-8-point-engine">8-point engine</a> &nbsp;·&nbsp;
  <a href="#6-flagship-demo--ramesh-k">Ramesh K.</a> &nbsp;·&nbsp;
  <a href="#7-edge-ai-benchmarks--hardware">Benchmarks</a> &nbsp;·&nbsp;
  <a href="#8-clinical-scope">Scope</a> &nbsp;·&nbsp;
  <a href="#9-privacy-security--regulatory-alignment">Privacy</a> &nbsp;·&nbsp;
  <a href="#10-repository-build--judge-test">Build &amp; judge test</a>
</p>

</div>

Nijoush is Telugu and Kannada *nija* (truth) plus *oushadham / oushadha* (medicine). The swan is the product mark. This README describes the Android app in this repository as it was measured on 20 Dec 2026. It does not add hospital testimonials or citation numbers that are not in the code or in `docs/reports/`.

---

## 1. Executive Summary & The Core Bridge

A patient arrives with a bag of home strips. The ward pharmacy stocks different brand names for the same salts. Fixed-dose combinations hide two drugs inside one strip. OTC pain and acidity tablets often never make the medication chart.

Nijoush is the bridge at that moment. The phone reads the strip, the voice note, or the spoken order. A local matcher turns the brand into salts. A deterministic Kotlin engine, not the language model, decides whether the order is safe to show the doctor. The doctor confirms. The phone prints a one-page care card and a NABH reconciliation record.

The language model never emits a dose, a stop decision, or a diagnosis. If the model file is missing, or the phone is hot, or the ward has no network, the safety engine still runs.

---

## 2. Clinical Problem & Indian Healthcare Context

### The discharge bag

The workflow this app is built for is a typical Indian ward discharge, not a US medication list:

- Four to eight home strips, plus unreported OTC tablets. The flagship seed uses `Telma-AM`, `Glycomet-GP2`, `Thyronorm 50 mcg`, `Ecosprin 75`, `Pan-D`, and OTC `Combiflam`.
- The hospital cupboard often does not stock the same brand. `Telma-AM` (telmisartan 40 mg + amlodipine 5 mg) can be written as `Tazloc-40` plus `Amlong-5`. `Pan-D` can be swapped for another pantoprazole + domperidone brand.
- One extra letter changes the salt. `Telma` is not `Telma-AM`. `Telma-AM` is not `Telma-AMH`. `Glycomet-GP1` is not `Glycomet-GP2`.

Doing that comparison by hand is slow. Nijoush is aimed at the bedside slot where a clinician has minutes, not a quiet pharmacy office. The design target is a **15 to 20 minute** manual reconciliation that does not fit a round of **50 to 300 bed** wards, or a Tier-2 / Tier-3 clinic whose Wi-Fi drops between the nursing station and the bed. Those figures are the product's operating context. They are not a published study result from this repository.

### The catalog

The on-device database is `android/app/src/main/assets/nijoush_drugs.db.gz`, built by `data/scripts/build_reference_drug_db.py`. Metadata row `db_version` is `2026.12.17-full`:

| Count | Value | Where it comes from |
| --- | ---: | --- |
| Source CSV rows read | 253,973 | `db_metadata.csv_rows_read` |
| Brands in the catalog | 254,012 | `drugs` and FTS4 `drugs_fts` |
| Salt rows | 366,267 | `drug_salts` |
| Curated triple-FDC inserts | 44 | `db_metadata.triple_fdcs_inserted` |
| CDSCO banned-FDC rules | 18 | `banned_fdcs` |
| Brands flagged by those rules | 2,329 | `db_metadata.banned_drugs_flagged_count` |
| Tier-1 safety rules | 25 | `safety_rules` |

The search index in this Android build is **FTS4**, not FTS5. The extra brands beyond the CSV are the curated FDC rows the builder inserts.

### NABH

NABH 6th Edition expects medication reconciliation when a patient is admitted, transferred, and discharged. The printed audit page is titled for `MOM.4(e)` and `AAC.4(a)` because that is the record a surveyor asks to see. Nijoush produces that page on the phone. It does not claim that a hospital becomes NABH-accredited by installing the app.

### Proposed rollout

This is a roadmap, not a signed contract and not a measured market:

1. **Validation.** One ward in a 50 to 300 bed hospital that is preparing for NABH, plus chronic-care OPD where the same home bag returns every month.
2. **Zero-server deployment.** The catalog, the patient database, and the optional Gemma file stay on the phone. No ward server is required for Offline Mode.
3. **Hospital subscription.** After clinicians trust the 8-point sheet and the PDF, a hospital can pay for devices, training, and the optional Online Boost key.
4. **ABDM scale.** Linking a national health ID or a facility registry is future work. This release has no ABDM client.

---

## 3. End-to-End 5-Step Clinical Workflow

The app is four screens. The clinical story is five steps because capture and verification are separate from the doctor's live order.

### Module 1 — Patient Hub and versioned chart

`PatientHubScreen` and `Module1ViewModel` list the ward. A clean install seeds **one** profile so a judge is not staring at an empty database: **Ramesh K., 68, male, Bed-14**, penicillin allergy, CKD with eGFR 48, and a confirmed v1 home baseline. `PatientRepositoryImpl` inserts that row inside a mutex. Hub startup calls the seed twice (ViewModel `init` and the first composition); without the lock the phone showed two Ramesh rows.

Versions are Room rows, not overwritten notes: `v1` home baseline, then a doctor order, then handover. `PatientDetailScreen` shows that trail and unlocks Doctor Mode only after initial meds exist, and Handover only after a doctor reconciliation exists.

### Module 2 — Home baseline intake

`IntakeScreen` takes a strip photo (CameraX), a gallery still, a typed search, or a voice note. Five languages are available for the family side of the product (`EN`, `TE`, `KN`, `HI`, `TA`) through `DoctorSpeechPlayer` and the handover script builder. Brand lookup hits the FTS4 catalog. `MathematicalDrugMatcher` returns three bands. Anything under 0.90 opens a verify sheet instead of a silent add. `ImageSanitizer` caps and compresses a photo before it is shown or sent.

### Module 3 — Doctor Mode

`DoctorVoiceModeScreen` speaks with the clinician. The first pass audits the home baseline. Each new utterance is one fresh LiteRT turn (`maxNumTokens = 4096`, thinking off). The model returns a small JSON intent. `ClinicalVerificationEngine` runs the 8 checks. Omitted home drugs stay visible until the doctor continues, stops, or holds them. Final Confirm is a human action. The model cannot sign the chart.

### Module 4 — Two PDFs, speech, teach-back, QR

`HandoverScreen` shows the care card and the NABH audit. `PatientBrochurePdfGenerator` and `NabhAuditPdfGenerator` draw them with bundled Rethink Sans and Plus Jakarta Sans. `PdfQrRenderer` writes a Zero-PHI payload: display code, version, allergies, risks, and medicine actions. It does not encode the name, the bed, or a phone number. The family can hear the plan offline. A teach-back toggle is stored on `HandoverRecordEntity` and forces a new PDF signature.

---

## 4. System Architecture

<img src="docs/assets/system_architecture.png" alt="Nijoush system architecture" width="920" />

The diagram is the 220 DPI web render of `docs/diagrams/nijoush_system_architecture.pdf`. The 1000 DPI PNG and the LaTeX source stay beside it for print.

### Hybrid separation

Perception and safety are different layers.

- **AI perceives.** OCR, a photo, or a sentence becomes a minified JSON intent: brand text, dose text, frequency, continue / stop / start. `PromptDiet` collapses pretty JSON before it is sent. `GuardrailSupervisor.scrubPhi` strips the stored name, bed, display code, and phone last-4 from text that would leave the phone.
- **Kotlin decides.** Salt identity, allergy class, FDC split, duplicate therapy, CDSCO bans, organ rules, STOPP/START, and timing are `ClinicalVerificationEngine` plus the 25 rows in `safety_rules`. The model is not asked which drug is safe.

If Online Boost is off, the Vertex client is not called. The Edge sheet's `TrafficStats` delta for that session is the number a judge can read. Offline Mode is expected to stay at **0 B**.

### Layers in this repository

| Layer | Package | Classes |
| --- | --- | --- |
| Ward UI | `ui.screens.module1` | `PatientHubScreen`, `AddPatientScreen`, `PatientDetailScreen`, `Module1ViewModel`, `ClinicalComplianceSheet` |
| Intake UI | `ui.screens.module2` | `IntakeScreen`, `IntakeViewModel`, `CameraCaptureSheet` |
| Doctor UI | `ui.screens.module3` | `DoctorVoiceModeScreen`, `DoctorVoiceModeViewModel` |
| Handover UI | `ui.screens.module4` | `HandoverScreen`, `HandoverViewModel` |
| Guard | `domain.agent` | `NijoushVoiceOrchestrator`, `GuardrailSupervisor`, `NijoushToolRegistry`, `PromptDiet` |
| On-device model | `data.ai.agent` | `LiteRtLmEngineManager`, `UnifiedDoctorIntentModels` |
| Optional cloud | `data.remote` | `VertexAiExpressClient` (`gemini-3-flash-preview`) |
| Match and safety | `domain.clinical` | `MathematicalDrugMatcher`, `SaltNormalizer`, `ClinicalVerificationEngine` |
| Catalog | `data.local.reference` | `DrugReferenceDatabase`, `DrugReferenceRepositoryImpl` |
| Chart | `data.local.patient` | `PatientDatabase`, `PatientRepositoryImpl` |
| Print | `data.pdf` | `HandoverDataAssembler`, `PatientBrochurePdfGenerator`, `NabhAuditPdfGenerator`, `PdfQrRenderer` |
| Phone health | `data.perf` | `ThermalGuard`, `EdgePerformanceMonitor` |
| Wiring | `di` | `DatabaseModule` |

`NijoushApplication.onTrimMemory` releases the LiteRT engine when the trim level is 10 or higher. `DatabaseModule.warmUpOnStartup` does **not** load Gemma. It marks the traffic baseline and extracts the drug database on `Dispatchers.IO`. SQLite is touched after the first frame.

---

## 5. Doctor Voice Mode & the 8-Point Engine

<img src="docs/assets/voice_mode_flowchart.png" alt="Doctor voice mode flowchart" width="520" />

Web render of `docs/diagrams/nijoush_voice_mode_flowchart.pdf` at 220 DPI.

### Mathematical Drug Matcher

`MathematicalDrugMatcher` scores a spoken or OCR brand against the catalog:

```
score = 0.45 * Jaro-Winkler(root) + 0.35 * Double Metaphone(root) + 0.20 * suffix/strength
```

A hard guardrail caps the score when the suffix or the strength disagrees. `AM` does not match `AMH`. `GP1` does not match `GP2`. A different leading character does not get a silent auto-accept. The three bands:

| Score | Band | What the UI does |
| --- | --- | --- |
| `>= 0.90` and not guardrail-capped | `RESOLVED_HIGH_CONFIDENCE` | Accept the brand |
| `0.70` to `0.89` | `NEEDS_VERIFICATION` | Show the top candidates. The verify sheet is the under-0.90 gate |
| `< 0.70` | `REJECTED_NOISE` | Drop the token |

`MathematicalDrugMatcherTest` locks `Telma-AM` and `Thyronorm` at or above 0.90, and checks that a wrong first letter such as "Tolo 650" is not auto-added.

### Eight deterministic checks

These titles are the strings in `ClinicalVerificationEngine.buildEightPointChecks`:

| # | Check | Clear means |
| --- | --- | --- |
| 1 | Allergy & Class Cross-Reactivity | No unanswered allergy conflict on the draft |
| 2 | Salt & mcg-to-mg Unit Math | No microgram salt left with a missing or implausible mg equivalent |
| 3 | Duplicates, Swaps & FDC Splits | Brand swaps and 1-to-2 splits are linked or explicitly overridden |
| 4 | Tier-1 Drug Interactions | No unresolved interaction or therapeutic duplication |
| 5 | Organ & Pregnancy Safety | No unresolved CKD, hepatic, or pregnancy alert |
| 6 | NABH Completeness & CDSCO Bans | The draft is non-empty, not a banned FDC, and not an incomplete order |
| 7 | STOPP/START v3 Geriatric | Home omissions are decided and geriatric STOPP alerts are resolved |
| 8 | Drug-Food & Timing Guidance | No timing mismatch left on the draft |

The 25 `safety_rules` rows are the data behind checks 4, 5, and 7 (NSAID plus antiplatelet bleed, penicillin class, CKD plus NSAID, dual ARB, and the rest of that table). The 18 `banned_fdcs` rows feed check 6.

---

## 6. Flagship Demo — Ramesh K.

A clean install shows one ward row. Open it and the home baseline is already confirmed.

| Home fact | What the doctor is supposed to notice | Check |
| --- | --- | --- |
| `Combiflam` (ibuprofen + paracetamol), OTC, SOS | Ibuprofen on eGFR 48, and a bleed risk beside `Ecosprin 75` (aspirin 75 mg) | 4 and 5 |
| A new `Augmentin 625` for infection | Amoxicillin against a documented penicillin allergy (rash, urticaria) | 1 |
| Hospital writes `Tazloc-40` + `Amlong-5` | Same salts as home `Telma-AM`. Taking both is a double dose. The engine treats it as a 1-to-2 split | 3 |
| Hospital brand for acidity | `Pan-D` (pantoprazole 40 mg + domperidone 30 mg) should swap 1-to-1, not be added on top | 3 |
| `Thyronorm 50 mcg` on the home list | Levothyroxine is easy to omit from a discharge sheet. It stays as an open home decision until the doctor continues it | 7 |
| `Glycomet-GP2` | Metformin 500 mg + glimepiride 2 mg. `GP1` must not be accepted as the same strip | Matcher guardrail |

<img src="docs/assets/patient_hub.png" alt="Patient Hub on a clean install showing Ramesh K." width="360" />

That hub frame is the release APK on phone `A001` after `pm clear`: **1 on ward**, Ramesh K., 68 yrs, Bed-14, 6 meds.

### Printed pages from the same generators

The pages below were exported on that phone by `PatientBrochurePdfGenerator` and `NabhAuditPdfGenerator` on 20 Dec 2026, then rasterized at 200 DPI. The record printed on them is **NJ-1005**, not the Ramesh seed. They are here so a reader can see the real type, the schedule grid, the NABH matrix, and the QR. They are not a relabelled Ramesh chart.

| Patient care card | NABH audit record |
| --- | --- |
| <img src="docs/assets/sample_patient_care_card.png" alt="Patient care card exported on device, record NJ-1005" width="420" /> | <img src="docs/assets/sample_nabh_audit.png" alt="NABH audit PDF exported on device, record NJ-1005" width="420" /> |
| `Nijoush_NJ-1005_v9_Patient_Care_Card.pdf`, **106,185 bytes**, 1 page | `Nijoush_NJ-1005_v10_NABH_Audit.pdf`, **113,986 bytes**, 1 page |

The unit-test PDF log in `docs/reports/TEST_AND_BUILD_REPORT.md` is a different thing. `TestPdfBackend` writes a stub (808 bytes for the 5-med fixture) because Robolectric on Windows has no libpdfium. Do not quote 808 bytes as the on-device page size.

---

## 7. Edge AI, Benchmarks & Hardware

`LiteRtLmEngineManager` is one engine, created on first use, guarded by a mutex. Each doctor turn opens a **fresh** conversation so the previous answer cannot leak into the next. `maxNumTokens` is 4096. Thinking is off. Idle unload is 180 seconds. `warmUpAsync()` is intentionally a no-op so launch does not pay for the model.

`ThermalGuard` reads `PowerManager` thermal status on API 29+. Severe and above refuses a new load. Below API 29 the status is treated as none. `onTrimMemory` drops the engine under memory pressure.

Backend choice is the SoC, not a compile flag:

- **MediaTek:** CPU(4) for the language model, vision, and audio. Mali GPU paths in this LiteRT-LM build were unstable.
- **Snapdragon:** GPU for the language model and vision, CPU(3) for audio.
- Anything else falls back through CPU.

The Edge Performance sheet is the second page of the info sheet on the hub. It samples `TrafficStats` for this uid, thermal status, battery temperature, PSS, and the last database and model latencies. It does not register a sticky listener.

### What was actually measured

From `docs/reports/TEST_AND_BUILD_REPORT.md`, on 20 Dec 2026:

| Measure | Result |
| --- | --- |
| Unit tests | **35 tests, 0 failures, 0 errors** (`:app:testDebugUnitTest`, 1m 14s) |
| Release lint | **0 errors**, 110 warnings, 1 hint |
| Signed APK | **169,495,517 bytes (161.64 MB)**, v2 signature, `zipalign -c -P 16` passed |
| Play App Bundle | **68,792,128 bytes (65.61 MB)** |
| Cold start | Phone `A001` (`Galaga`), `LaunchState: COLD`, **TotalTime 353 ms**, `Status: ok` |
| Crash log | No `FATAL EXCEPTION` in `docs/reports/cold-start-logcat.txt` |
| Native ABIs | `arm64-v8a` only, JNI stored uncompressed for 16 KB pages |

The APK is larger than the AAB because the native libraries are uncompressed. LiteRT and ML Kit `.so` files that could not be stripped are packaged as they are.

### Two hardware tiers

| | Standard tier, measured | Flagship tier, not measured here |
| --- | --- | --- |
| Phone | CMF-class `A001` / `Galaga` used for this release | iQOO 16 (Snapdragon class, 12 GB or 16 GB) |
| What we know | Cold start 353 ms. Hub showed one Ramesh row. Swan splash, no robot flash. Gemma file on that phone is **2,481,831,936 bytes** and was preserved outside app data during `pm clear` | The engine will select the Snapdragon GPU vision path when `ro.soc.manufacturer` says Qualcomm. No latency number in this repo was taken on an iQOO 16 |

Do not read the 353 ms as an iQOO number.

---

## 8. Clinical Scope

| In scope | Out of scope |
| --- | --- |
| General wards and step-down beds, where home strips meet hospital stock | ICU, IV titration, and any drip whose rate is the order |
| Chronic OPD: the same bag returns, the same omissions recur | Pediatric dosing. The product refuses that scope in the in-app notice |
| Clinics that can run Offline Mode when the network is down | A patient using the app alone, with no clinician to confirm the order |
| Human-confirmed reconciliation, care card, and NABH PDF | A full hospital system: registration, billing, diagnosis, or autonomous prescribing |

`ClinicalComplianceSheet` states the same boundary in the app: clinical decision support for a licensed clinician, not a diagnostic device, not an autonomous prescriber.

---

## 9. Privacy, Security & Regulatory Alignment

Full notes: [`docs/reports/SECURITY_PRIVACY_AUDIT.md`](docs/reports/SECURITY_PRIVACY_AUDIT.md). Play Console answers: [`docs/reports/PLAY_STORE_RELEASE_CHECKLIST.md`](docs/reports/PLAY_STORE_RELEASE_CHECKLIST.md).

- **Human in the loop.** CDSCO medical-device software expects a clinician to confirm a suggestion. Nijoush follows that shape. This repository is not a CDSCO license, a CE mark, or an FDA clearance.
- **DPDP.** The chart lives in `patients.db` on the phone. `android:allowBackup="false"`. Cloud backup and device transfer exclude that database, its `-wal` / `-shm` files, handover PDFs, and models.
- **Zero-PHI text.** `GuardrailSupervisor.scrubPhi` runs before an Online Boost prompt. Photos and audio sent on the Online Boost path are the captured bytes. Pixels are not redacted. Use Offline Mode when a label shows a name.
- **Permissions.** `INTERNET`, `CAMERA`, `RECORD_AUDIO` only. Camera and microphone have a rationale dialog and an Open App Settings action after a permanent deny.
- **Network.** Cleartext is off. `network_security_config.xml` trusts system CAs only. Vertex and the optional Hugging Face model download are HTTPS.
- **FileProvider.** `exported="false"`, `grantUriPermissions="true"`, paths limited to `handover_pdfs/`.
- **Secrets.** `local.properties`, `keystore.properties`, and `*.jks` are gitignored. The release keystore is not in Git. A Vertex key in `local.properties` is compiled into `BuildConfig` if you set one. Leave it empty for a build that cannot call the cloud.

---

## 10. Repository, Build & Judge Test

```
.
├── android/                 Kotlin app. Catalog asset: app/src/main/assets/nijoush_drugs.db.gz
├── data/scripts/            build_reference_drug_db.py
├── data/curated/            CDSCO and Tier-1 inputs used by the builder
├── docs/assets/             Web PNG renders for this README
├── docs/diagrams/           LaTeX sources, PDFs, 1000 DPI PNGs
├── docs/reports/            Test, security, and Play checklists
├── docs/releases/           Local APK and AAB. Gitignored. Attached to the GitHub Release
├── evals/                   Optional cloud eval script. Not the release gate
└── logo.png                 Source swan
```

Ignored on purpose: `local.properties`, `keystore.properties`, `*.jks`, `*.litertlm`, `*.apk`, `*.aab`, `*.db` (the uncompressed catalog is 117 MB), `data/raw/`, `build/`, `.gradle/`, `.idea/`. The **compressed** catalog (34.8 MB) is the one exception, because a clone has to be able to build.

### Build

From `android/` in PowerShell:

```powershell
# android/local.properties
# sdk.dir=C:\\Users\\you\\AppData\\Local\\Android\\Sdk
# VERTEX_AI_API_KEY=

.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain
.\gradlew.bat :app:assembleRelease --no-daemon --console=plain
```

Release signing reads `android/keystore.properties` if that file exists. Without it, a release build has no upload signature. Debug builds do not need it.

The optional model is not inside the APK. Place `gemma-4-E2B-it.litertlm` in:

```
/storage/emulated/0/Android/data/com.nijoush.app/files/models/
```

or import it from the info sheet. The sheet checks for about 3.2 GB free before a download. If the file is absent, Doctor Mode still opens on the rule engine and ML Kit.

### Two-minute judge test

1. Install `Nijoush-v1.0.0-release.apk` from the GitHub Release (161.64 MB). Package `com.nijoush.app`.
2. Cold start should be a white screen and the swan, then Patient Hub. You should see **one** patient: Ramesh K., Bed-14, 6 meds.
3. Open Ramesh. Read the home baseline: Telma-AM, Glycomet-GP2, Thyronorm, Ecosprin, Pan-D, Combiflam. Penicillin and eGFR 48 are on the chart.
4. Tap the info mark in the hub bar. Read the clinical-scope notice, the privacy note, and the model line. Open Edge performance and confirm the traffic line.
5. Add a patient or clear the ward from that same sheet if you want a blank phone. Clearing deletes Room rows and cached handover PDFs. It does not delete a model file you stored outside app data.

---

<p align="center">
  <img src="docs/assets/splash_swan.png" alt="White swan splash on a cold start" width="280" />
</p>
