# Nijoush security and privacy audit

Audit date: 2026-12-20. Scope: Android app `com.nijoush.app` version `1.0.0` (versionCode 1), source under `android/`. This file records what the current source does. It does not claim a third-party penetration test.

## Identity and SDK

| Item | Value |
| --- | --- |
| applicationId | `com.nijoush.app` |
| versionName | `1.0.0` |
| versionCode | 1 |
| minSdk | 26 |
| targetSdk | 36 (repo compile SDK; not lowered to 35) |
| compileSdk | 36 |
| Native ABIs | `arm64-v8a` only |
| JNI packaging | `packaging.jniLibs.useLegacyPackaging = false` (uncompressed JNI, 16 KB page-size compatible packaging) |
| Release debuggable | `false` |
| Release minify | `true` (R8). Resource shrinking is `false` so bundled fonts stay in the APK. Device proof is in `TEST_AND_BUILD_REPORT.md`. |

## Permissions

`AndroidManifest.xml` declares only:

- `android.permission.INTERNET` — optional Online Boost and the optional Gemma model download.
- `android.permission.CAMERA` — medicine-strip and document capture. `android.hardware.camera` is `required=false`.
- `android.permission.RECORD_AUDIO` — clinician voice orders.

No `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `ACCESS_NETWORK_STATE`, location, contacts, SMS, or advertising-id permission. PDF export uses `MediaStore` on API 29+ and the app FileProvider. Camera and microphone requests go through `rememberGuardedPermissionRequest`: a rationale dialog on the first ask and on a temporary deny, then **Open App Settings** (`ACTION_APPLICATION_DETAILS_SETTINGS`) after a permanent deny. Call sites are intake (camera and microphone) and Doctor voice mode (microphone).

## Backup and data at rest

- `android:allowBackup="false"`.
- `android:dataExtractionRules="@xml/data_extraction_rules"`.
- `android:fullBackupContent="@xml/backup_rules"`.
- Both cloud-backup and device-transfer rules exclude `patients.db`, `patients.db-shm`, `patients.db-wal`, `handover_pdfs`, `models`, `reference`, and external `models`.
- `clearAllPatientProfiles()` deletes Room patient rows (items, versions, handovers, audit logs, allergies, conditions, patients) and cached handover PDFs. It writes `filesDir/clinical_seed_suppressed` so the next launch does not immediately reseed. It does not delete `models/` or the reference drug database.

## Network

- `android:usesCleartextTraffic="false"`.
- `res/xml/network_security_config.xml` sets `cleartextTrafficPermitted="false"` and trusts system CAs only.
- No `http://` URL in Kotlin or XML resources (xmlns declarations only).
- Online Boost calls `https://aiplatform.googleapis.com/...:generateContent` (`VertexAiExpressClient`).
- Optional model download uses `https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm`.
- No Firebase, Crashlytics, Sentry, or advertising SDK in the app sources.

## FileProvider

`androidx.core.content.FileProvider` is `android:exported="false"` and `android:grantUriPermissions="true"`. `res/xml/file_paths.xml` exposes only:

- `files-path` `handover_pdfs/`
- `cache-path` `handover_pdfs/`

The provider does not expose the cache root, the patient database, or the model directory.

## Zero-PHI behavior

Patient rows stay in on-device Room (`patients.db`). `GuardrailSupervisor.scrubPhi` runs on clinician text before an Online Boost prompt. It replaces the stored name tokens, bed or UHID, display code, and phone last-4, and it masks phone-shaped, Aadhaar-shaped, bed-shaped, and `NJ-` code patterns. `buildZeroPhiClinicalContext` sends age, sex, allergy class, eGFR or liver or pregnancy flags, and medicine brand names. It does not send the name, bed, display code, or phone. `Module3DoctorModeTest` asserts that context does not trip `containsPhi`.

Offline Mode does not call Vertex. The Edge Performance sheet samples `TrafficStats` for this app uid since process start and prints `0 B` when the delta is zero.

Residual limit, stated on purpose: Online Boost image and audio calls upload the captured JPEG or audio bytes. Pixel contents of a photographed prescription are not redacted. Text scrubbing does not change those bytes. Use Offline Mode when a label shows a patient name. The in-app sheet tells the clinician that identity stays on the phone and that Offline Mode sends 0 B; the image path above is the exception.

`local.properties` currently contains `VERTEX_AI_API_KEY` (53 characters). The value is compiled into `BuildConfig` and can be recovered from a release APK. This report does not print it. Before a public Play rollout, restrict that key to the Vertex `generateContent` method, put a quota on it, and rotate it. Do not commit `local.properties`.

## CDSCO / DPDP posture

The in-app Clinical & privacy sheet (`ClinicalComplianceSheet`) states that Nijoush is clinical decision support for a licensed clinician, not an autonomous prescriber or a diagnostic device, and that ICU care, IV titration, oncology dosing, and pediatric dosing are out of scope. A clinician confirms every order. That matches the human-in-the-loop expectation for CDSCO medical-device software. It is an in-app notice, not a CDSCO license and not a DPDP registration.

DPDP alignment of the build: patient identity is stored only on the device, backup and device-transfer of `patients.db` are excluded, and text sent to Online Boost is scrubbed first. There is no account system and no analytics SDK.

## Secrets in git

Root `.gitignore` includes `*.jks`, `*.keystore`, `keystore.properties`, `android/keystore.properties`, `*.apk`, and `*.aab`. The release keystore is `android/keystore/nijoush-release.jks`. Signing reads `android/keystore.properties` only when that file exists. Neither file belongs in git. The password is not written in this report.

## Lint

`:app:lintRelease` completed with **0 errors, 110 warnings, 1 hint** (see `TEST_AND_BUILD_REPORT.md`). No AllowBackup, cleartext, or exported-provider findings. Remaining warnings are dependency-newer-version notes, `InlinedApi` on thermal constants that are only read inside an API 29 branch (the inlined integer is safe on API 26–28), and an `OldTargetApi` note on target SDK 36.
