# 03. Product Specification & Features

> **Scope**: Complete MVP specification for NIJOUSH (8 core capabilities + 4 strict hackathon scope boundaries), ward user personas, the 60-second bedside reconciliation workflow, and B2B/SDK monetization path for Indian mid-size hospitals.

---

## 1. User Personas & Clinical Needs

| Persona | Role in 50–300 Bed Ward | Core Pain Point | How NIJOUSH Helps |
| :--- | :--- | :--- | :--- |
| **Primary: Ward Duty Nurse** *(e.g., Sister Anitha, 25 beds/shift)* | Captures home strips, asks patient about OTC meds, prepares discharge folder. | Cannot decode messy doctor handwriting or check if `Tazloc-40` + `Amlong-5` duplicates `Telma-AM` during a busy discharge rush. | Scans strips/sheets in **<15s**, confirms only low-confidence (`<90%`) crops with 1 tap, and gets instant visual conflict cards. |
| **Primary: Junior Resident Doctor (RMO)** | Writes and signs off discharge summaries under consultant oversight. | Liable for omitted chronic drugs (e.g., `Thyronorm 50`) or allergy misses (`Augmentin 625` in Penicillin allergy) during late-evening sign-offs. | Reviews deterministic molecular diff grouped by severity (`CRITICAL` / `MODERATE`), resolves flags, and taps **Doctor Sign-Off** to generate the NABH audit PDF. |
| **Primary: Clinical Pharmacist** *(where available)* | Audits high-risk polypharmacy and NABH MOM compliance. | Spends 20–30 minutes manually looking up FDC compositions and CDSCO Section 26A bans. | Gains instant salt decomposition across **253,973 Indian brands**, multi-salt FDC patches, and provenance-linked Tier-1 alerts. |
| **Secondary: Elderly Chronic Patient & Family** *(e.g., Ramesh Uncle & daughter)* | Manages 5–8 daily tablets across home and post-discharge regimens. | Takes old home brand (`Telma-AM`, `Pan-D`) alongside new hospital brand (`Tazloc-40` + `Amlong-5`, `Pantocid-D`), causing double-dosing. | Receives a visual **Family Care Card** + **5-language spoken audio summary** (`hi-IN`, `te-IN`, `kn-IN`, `ta-IN`, `en-IN`) explicitly stating which home strip to **STOP** and which to **START**. |

---

## 2. MVP Feature Breakdown (8 Core Features)

| # | Feature Name | Functional Specification | Verification / Implementation Module |
| :--- | :--- | :--- | :--- |
| **F1** | **3-Bucket Bedside Capture** | Isolates captured medications into strict clinical buckets: `HOME` (camera strip/bag scan), `VOICE` (patient/family OTC intake), and `DISCHARGE` (ML Kit Document Scanner + OCR). | `BedsideCaptureScreen.kt`, `MlKitOcrRouter.kt` |
| **F2** | **`<90%` Confidence Nurse Confirmation Gate** | Any OCR-extracted line item with `ocr_confidence < 0.90` blocks `nabh_ready` sign-off and opens a focused 1-tap verification modal showing the **exact cropped strip/handwriting image** alongside top FTS5 matches. | `ConfidenceCropModal.kt`, `MolecularDiffEngine` |
| **F3** | **Offline Indian Drug Catalog (SQLite FTS5 + BM25)** | Queries **253,973+ Indian pharmaceutical brands** locally via SQLite FTS5 (`unicode61 remove_diacritics 2`) plus curated **3/4-drug FDCs** (`triple_fdcs_patch.csv`) and **CDSCO Section 26A banned FDCs** (`cdsco_banned_fdcs_curated.csv`). | `data/scripts/build_drug_db.py`, `DrugDatabaseHelper.kt` |
| **F4** | **Deterministic Brand-to-Salt Molecular Diff Engine** | Decomposes every brand into canonical salts (`SaltComponent` with normalized `strength_mg` so `50 mcg = 0.05 mg`) and emits exact findings: `ALLERGY_CONFLICT`, `DUPLICATE_THERAPY`, `BRAND_SWITCH_EQUIVALENCE` (1-to-1 & 1-to-N FDC split), `SAME_CLASS_DUPLICATION`, `OMITTED`, `DOSE_MODIFIED`, `NEWLY_ADDED`, `MATCHED`, `BANNED_FDC_ALERT`, `UNRESOLVED_BRAND`. | `poc/nijoush_diff_engine.py`, `MolecularDiffEngine.kt` |
| **F5** | **Curated Tier-1 Clinical Safety Rules Engine** | Evaluates 20+ offline deterministic rules (`tier1_safety_rules.json`) across `DISCHARGE ∪ VOICE`: NSAID + Antiplatelet GI bleed (`Combiflam` + `Ecosprin 75`), Penicillin allergy + Amoxicillin (`Augmentin 625`), Paracetamol `> 4000 mg/day`, Dual Sulfonylurea, CKD (`eGFR < 60`) + NSAID, and 15+ additional high-severity pairs. | `data/curated/tier1_safety_rules.json`, `MolecularDiffEngine.kt` |
| **F6** | **Provenance Fact-Verifier (Zero Hallucination Gate)** | Cross-checks any optional on-device `LiteRT-LM` or Zero-PHI cloud extraction against the deterministic SQLite DB and curated rules; blocks ungrounded claims as `UNVERIFIED_BLOCKED`. | `ProvenanceFactVerifier.kt`, `poc/nijoush_diff_engine.py` |
| **F7** | **Optional Zero-PHI GCP Cloud Boost** | When online and toggled for illegible handwriting (`<90%` OCR) or high-clarity vernacular audio: `PiiRedactor` strips patient name, Indian mobile (`+91...`), Aadhaar, and UHID locally (`pii_redacted = true`), then sends **only the cropped drug line** to Cloud Run -> Vertex AI (`gemini-3.8-flash` / `gemini-3.5-flash-lite`). | `PiiRedactor.kt`, `GcpCloudBoostClient.kt`, `backend/main.py` |
| **F8** | **NABH MOM Audit PDF & 5-Language Family Care Card** | Generates a native Android `PdfDocument` reconciliation sheet for the physical ward chart (NABH 6th Ed MOM.4-e) plus a clear **Family Care Card** with spoken instructions in Hindi, Telugu, Kannada, Tamil, and Indian English (`Cloud TTS Neural2/Chirp` with offline `Android TextToSpeech` fallback). | `NabhPdfGenerator.kt`, `VernacularAudioSpeaker.kt`, `DoctorSignOffScreen.kt`, `FamilyCardScreen.kt` |

---

## 3. Explicit Out-of-Scope Hackathon Boundaries (4 Guardrails)

To keep clinical risk near zero and maintain strict regulatory safety (CDSCO MDSW July 2026), NIJOUSH explicitly excludes:

1. **No Autonomous Prescribing or Dose Modification**: NIJOUSH never writes prescriptions, alters doses automatically, or overrides physician orders. Every action requires explicit clinician review and sign-off.
2. **No Full Live Hospital ERP/HL7 FHIR Integration in MVP**: Standalone ward copilot operation via bedside scan + NABH PDF export avoids 6-month hospital IT integration delays during pilot deployment.
3. **No Unverified Tier-2/3 Long-Tail Herbal/Ayurvedic Molecular Parsing**: Unrecognized traditional/herbal products are surfaced as `UNRESOLVED_BRAND` for manual RMO review rather than guessed by an LLM.
4. **No Patient Cloud Profile Storage / Longitudinal EHR Hosting**: All patient sessions stay strictly in local device storage (`ReconciliationSessionStore`), ensuring zero cloud PHI retention.

---

## 4. The Bedside 60-Second Workflow

| Time Window | User Action | System Execution | Output / Safety Gate |
| :--- | :--- | :--- | :--- |
| **0–15 sec** | Nurse selects patient bed alias/allergies/eGFR, scans **Home** tablet strips + captures **Voice** OTC note (`Combiflam`), then scans **Discharge** sheet. | CameraX + ML Kit Document Scanner crops sheets; ML Kit Text Recognition v2 extracts drug lines with per-token confidence. | Items tagged cleanly into `HOME`, `VOICE`, `DISCHARGE` buckets. |
| **15–30 sec** | If any handwritten token has confidence `< 0.90`, Nurse taps **1-tap Confirm** on the `ConfidenceCropModal` (optional Zero-PHI cloud boost if toggled). | `PiiRedactor` strips PHI before any optional cloud crop; on-device `LiteRT-LM` normalizes raw string without inventing salts. | `needs_nurse_confirmation` drops to `0`. |
| **30–45 sec** | Automatic transition to **Reconciliation Review** (`White Liquid-Glass` deck). | `SQLite FTS5` resolves brands; `MolecularDiffEngine` computes salt-level diff + `tier1_safety_rules.json` + `banned_fdcs`; `ProvenanceFactVerifier` verifies every alert. | Color-coded findings: Rose-Crimson (`#D92D4B`) for `CRITICAL`, Mineral Amber (`#C97A10`) for `MODERATE`, Aqua (`#22B8B0`) for `INFO`. |
| **45–60 sec** | Junior Resident reviews flags, records clinical resolution, signs off, and taps **Export NABH PDF & Play Family Audio**. | `NabhPdfGenerator` writes chart-ready PDF; `VernacularAudioSpeaker` reads simplified **STOP / CONTINUE / START** plan in patient's mother tongue. | Signed NABH MOM.4-e audit trail + family clarity preventing 2x home dosing. |

---

## 5. B2B & SDK Monetization Path (Post-Hackathon Scale)

1. **Tier 1 — Ward Copilot SaaS (50–300 Bed Private & Trust Hospitals)**:
   - Per-ward or per-bed monthly subscription bundled around **NABH 6th Edition MOM audit readiness** and readmission reduction (zero cloud infra required for offline tier).
2. **Tier 2 — Embedded MedRec SDK for Indian HMS/ABDM Platforms**:
   - License NIJOUSH's lightweight Kotlin/SQLite FTS5 deterministic diff library (`BrandSaltCanonicalizer` + `MolecularDiffEngine` + `triple_fdcs_patch` + `cdsco_banned_fdcs`) as an offline-capable module to Indian clinic/hospital platforms (e.g., ABDM-compliant HMS vendors).
3. **Tier 3 — Zero-PHI Cloud Boost Add-On**:
   - Metered enterprise API (`Cloud Run` + `Vertex AI` + `Cloud TTS Neural2/Chirp`) for high-volume tertiary wards handling heavy handwritten cursive discharges and regional voice instructions.
