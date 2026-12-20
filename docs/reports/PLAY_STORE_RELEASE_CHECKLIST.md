# Nijoush Play Console checklist

App: Nijoush. Package: `com.nijoush.app`. Version: `1.0.0` (versionCode 1). Target SDK 36. Min SDK 26. ABI: `arm64-v8a`. Use this as the form answers. Play Console still requires a public Privacy Policy URL before production review. This repo does not host that URL.

Artifact paths and sizes are filled in `TEST_AND_BUILD_REPORT.md` after the signed build.

## 1. Store listing facts

- App name: Nijoush
- Category: Medical (clinical decision support for licensed clinicians)
- Not a game. Not for children. Target audience: licensed clinicians. Age rating should exclude children; the product refuses pediatric dosing.
- Short description draft: On-device clinical decision support for ward medication reconciliation. A clinician confirms every order.
- Full description must repeat: not an autonomous prescriber, not a diagnostic device, out of scope for ICU, IV titration, oncology dosing, and pediatric dosing.

## 2. Privacy Policy summary (paste into the hosted policy)

Nijoush stores patient profiles, allergies, conditions, medication versions, and handover PDFs only on the phone, in the app's private storage. Android backup and device-to-device transfer of that database are turned off. The app does not create an account and does not ship an analytics or advertising SDK.

Optional Online Boost sends scrubbed clinical text to Google Vertex AI over HTTPS (`gemini-3-flash-preview`). Scrubbing removes the stored name, bed or UHID, display code, and phone last-4 from that text. The text can still contain age, sex, allergy class, kidney or liver or pregnancy flags, and medicine names. If the clinician turns Online Boost on for a photo or a voice clip, that JPEG or audio is uploaded as captured. Pixel contents are not redacted. Offline Mode does not make that call. A network counter in the app is expected to stay at 0 B for an offline turn.

The optional on-device model `gemma-4-E2B-it.litertlm` downloads over HTTPS from Hugging Face only when a clinician taps download, or the clinician can import a local file. The model file is not a patient record.

Camera and microphone are used only after a runtime prompt, for medicine capture and voice orders. If the clinician permanently denies either permission, the app explains why and offers Open App Settings.

The clinician can load one demo profile (Ramesh K., Bed-14) or clear all patient profiles and cached handover PDFs from the info sheet on the patient hub.

Contact block: add the legal entity name, address, and email before publishing. Do not publish until that block is real.

## 3. Data Safety form answers

| Question | Answer |
| --- | --- |
| Does the app collect or share any of the required user data types? | Yes, only when the clinician uses Online Boost or downloads the optional model. The patient database itself stays on the device. |
| Is all data encrypted in transit? | Yes. Cleartext is blocked. Calls are HTTPS to Google Vertex AI or Hugging Face. |
| Do you provide a way for users to request data deletion? | Yes, in the app: Clear All Patient Profiles deletes local Room rows and cached handover PDFs. There is no cloud patient account to delete. |
| Health info | Collected on device. Shared with Google Vertex AI only if Online Boost is used (age, sex, allergies, organ flags, medicine names, and any JPEG or audio the clinician sends). Not used for advertising. Not sold. |
| Photos | Optional. Camera. Processed on device for ML Kit or on-device Gemma. Shared only on the Online Boost image path. |
| Audio | Optional. Microphone. Same split: on device by default, uploaded only on the Online Boost audio path. |
| Files and docs | Handover PDFs are created on device and shared by the clinician through the system share sheet (FileProvider, handover PDFs only). |
| Personal identifiers (name) | Stored on device. Stripped from Online Boost text. Can appear inside a photographed page if the clinician uploads that photo. |
| Device or other IDs | Not collected by app code. No advertising ID permission. |
| Data shared with third parties | Google (Vertex AI) when Online Boost runs. Hugging Face when the clinician downloads the model. |
| Purpose | App functionality. Not analytics, not advertising, not account management. |
| Is collection optional? | Online Boost and model download are optional. The app runs the on-device safety engine without them. |

## 4. Health apps declaration

Answer the Play Health Apps form as a clinical decision-support tool, not as a diagnostic or treatment device:

- The app does not claim to diagnose, treat, or autonomously prescribe.
- A licensed clinician reviews every order. The app is a human-in-the-loop aid.
- Out of scope, and stated in the app: ICU care, IV titration, oncology dosing, pediatric dosing.
- It does not connect to an electronic health record, a hospital ADT feed, or a pharmacy dispensing system.
- It is not an emergency or suicide-prevention app. It is not a symptom checker for the public.
- It does not provide fertility, pregnancy outcome, or pediatric dosing guidance. Pregnancy is only an organ-safety flag for the clinician.
- Regulatory status to declare honestly: in-app CDSCO MDSW-style notice only. Do not claim a CDSCO license, CE mark, or FDA clearance unless a real certificate exists. None is in this repository.
- Health data is stored on device. Optional cloud processing is the Online Boost path in section 3.

## 5. Offline AI model delivery

- Preferred file: `gemma-4-E2B-it.litertlm` (LiteRT-LM / Gemma 4 E2B).
- The release APK does not embed the multi-gigabyte model. The drug reference database `nijoush_drugs.db.gz` does ship inside the APK and is extracted lazily on a background thread.
- On device the app looks in app-external `models/` and then internal `files/models/`.
- The info sheet shows path and size when the file is present, checks for about 3.2 GB free before download, shows a progress bar, and can import a local file. A too-small or HTML response is rejected.
- If the file is absent, Doctor Mode falls back to the on-device rule engine and ML Kit. The app still opens.
- Play policy: a large model downloaded after install must be disclosed on the store listing (optional download, size about 2.3 GB for the file used in this project, network required only for that download). Do not mark the app as fully offline if the listing also advertises Online Boost.
- 16 KB page size: native libraries are packaged uncompressed (`useLegacyPackaging = false`) and only `arm64-v8a` is included.

## 6. Keystore backup reminder

The upload key is `android/keystore/nijoush-release.jks`, alias `nijoush`, RSA 2048, validity 10000 days, distinguished name `CN=Nijoush, OU=Clinical, O=Nijoush, L=Hyderabad, ST=Telangana, C=IN`.

Back up both the `.jks` file and `android/keystore.properties` to an offline store before any Play upload. Losing the upload key blocks updates to this application id. The password is only in `keystore.properties`. It is not copied into this checklist. Both files are gitignored. Do not email them and do not commit them.

Play App Signing: enroll in Play App Signing on the first upload so Google holds the app signing key. Keep this jks as the upload key.

## 7. Before you press Rollout

- Host the privacy policy and paste the URL into Play Console.
- Restrict and rotate the Vertex API key that is compiled into this build (see the security audit). An empty key disables Online Boost and leaves Offline Mode working.
- Complete the health declaration, data safety, content rating, and target audience (not children).
- Upload the signed `.aab`, not the APK, for Play. Keep the APK for sideload and the judge phone.
- Confirm the listing repeats the human-in-the-loop and out-of-scope limits.
- Internal testing track first. Production only after a clinician reads the disclaimer on a release build.
