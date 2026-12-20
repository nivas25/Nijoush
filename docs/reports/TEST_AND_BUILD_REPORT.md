# Nijoush test and build report

Date: 2026-12-20. Package `com.nijoush.app`, version `1.0.0` (versionCode 1). Commands were run from `android/` with `--no-daemon --console=plain`.

## Unit tests

Command:

```
.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain
```

Result: **BUILD SUCCESSFUL in 1m 14s**. XML results at `android/app/build/test-results/testDebugUnitTest/`, all stamped `2026-12-20T17:43Z`.

**35 tests, 0 failures, 0 errors.**

| Class | Tests | Failures |
| --- | ---: | ---: |
| DrugReferenceRepositoryTest | 1 | 0 |
| HandoverPdfGeneratorTest | 3 | 0 |
| HandoverViewModelTest | 1 | 0 |
| MathematicalDrugMatcherTest | 4 | 0 |
| Module1ViewModelTest | 1 | 0 |
| Module2IntakeTest | 5 | 0 |
| Module3DoctorModeTest | 6 | 0 |
| OnlineOfflineParityTest | 5 | 0 |
| PatientDetailViewModelTest | 1 | 0 |
| PatientHubViewModelTest | 3 | 0 |
| PatientRepositoryTest | 3 | 0 |
| PromptDietTest | 2 | 0 |

Two failures from the first full run were fixed before this green run:

- `Module1ViewModelTest` expected the old four-patient ward (`expected <4> but was <1>`). The empty database now seeds only Ramesh K. The test expects 1 profile, then 2 after Kaveriamma N. is saved.
- `HandoverViewModelTest` timed out at 5 seconds waiting on a StateFlow value that can be observed before the teach-back callback is visible. The test now pumps the test scheduler until the Room hook and the confirmed flag are both set.

A later device install showed two Ramesh rows. Hub `init` and the first `LaunchedEffect` both called `ensureInitialWardSeedIfEmpty()` before either insert committed. `PatientRepositoryImpl` now holds a mutex around that check-and-insert and around `loadCleanDemoCase()`. `PatientRepositoryTest.concurrentEmptySeedInsertsOneRamesh` covers two overlapping calls. The 35-test run above includes that test.

## Lint

Command:

```
.\gradlew.bat :app:lintRelease --no-daemon --console=plain
```

Result: **BUILD SUCCESSFUL in 8m 54s**.

**0 errors, 110 warnings, 1 hint.**

Report: `android/app/build/reports/lint-results-release.html` and `lint-results-release.txt`. No AllowBackup, cleartext, or exported-provider errors. Warnings are newer-dependency notes, `InlinedApi` on thermal-status constants that are only read inside the API 29 branch, and `OldTargetApi` on target SDK 36. This lint run was before the seed mutex. That change does not touch the manifest, resources, or permissions.

## Release artifacts

Command:

```
.\gradlew.bat :app:assembleRelease :app:bundleRelease --no-daemon --console=plain
```

Result: **BUILD SUCCESSFUL in 7m 40s**. `isMinifyEnabled = true`, `isShrinkResources = false`, `isDebuggable = false`. R8 stayed on because this minified APK installed and cold-started with no `AndroidRuntime` crash.

| Artifact | Bytes | MB |
| --- | ---: | ---: |
| `docs/releases/Nijoush-v1.0.0-release.apk` | 169,495,517 | 161.64 |
| `docs/releases/Nijoush-v1.0.0-release.aab` | 68,792,128 | 65.61 |

Gradle outputs, same bytes for the APK: `android/app/build/outputs/apk/release/app-release.apk` and `android/app/build/outputs/bundle/release/app-release.aab`. `*.apk` and `*.aab` are gitignored.

`apksigner verify`: v2 scheme true, v1/v3/v4 false, one signer. Certificate DN `CN=Nijoush, OU=Clinical, O=Nijoush, L=Hyderabad, ST=Telangana, C=IN`. Certificate SHA-256 `982f51a06c8f76fc342d70caa132602d5cacbe85ea88b9592191511f1f731827`. RSA 2048.

`zipalign -c -P 16 4` on the APK: **exit 0** (16 KB alignment check passed). Native ABIs are `arm64-v8a` only and `jniLibs.useLegacyPackaging = false`.

The APK is larger than the AAB because JNI libraries are stored uncompressed for 16 KB pages. Several LiteRT and ML Kit `.so` files could not be stripped and were packaged as-is (`libLiteRt.so`, `liblitertlm_jni.so`, `libmlkit_google_ocr_pipeline.so`, and the other names in the release log).

## PDF size check

`HandoverPdfGeneratorTest` passed. Its own log line, from `TEST-com.nijoush.app.HandoverPdfGeneratorTest.xml`, is the test PDF backend, not a device `PdfDocument` export of this release:

- 5-med care card: 1 page, 808 bytes
- 5-med NABH: 1 page, 808 bytes
- 14-med care card: 2 pages, 1,383 bytes
- 14-med NABH: 3 pages, 1,957 bytes

The test also requires a `%PDF-` header, a non-empty file, and a 500 KB cap on the 5-med pair. This install was not used to export a new care-card or NABH file, so those stub sizes are not the on-device PDF size.

## Device cold start

Phone: `001976575000709`, `product:GalagaIND`, `model:A001`, `device:Galaga`.

The previous debug install could not be updated in place (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, signatures differ). It was uninstalled, then the release APK was installed. `adb shell pm clear com.nijoush.app` was run again before the final install so the duplicate Ramesh rows from the first release APK were wiped.

The side-loaded model was copied to `/sdcard/Download/Nijoush/gemma-4-E2B-it.litertlm` before any clear. `stat` stayed **2,481,831,936** bytes before `pm clear`, after `pm clear`, and after uninstall. After the final launch it was copied back to `/storage/emulated/0/Android/data/com.nijoush.app/files/models/gemma-4-E2B-it.litertlm`. Both paths `stat` to **2,481,831,936**.

Timed launch after `am force-stop`:

```
Status: ok
LaunchState: COLD
Activity: com.nijoush.app/.MainActivity
TotalTime: 353
WaitTime: 355
```

`adb logcat -d -t 600` saved at `docs/reports/cold-start-logcat.txt`. No `FATAL EXCEPTION`, `AndroidRuntime`, or `Fatal signal`.

`docs/reports/cold-start-frame.png` is a white screen with the Nijoush swan centered. No green Android robot. `docs/reports/cold-start-settled.png` is Patient Hub: **1 on ward**, one row, **Ramesh K., 68 yrs, Bed-14, 6 meds**, info icon in the top bar, Offline · 1 record.
