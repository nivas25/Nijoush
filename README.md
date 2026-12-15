<div align="center">

<img src="assets/nijoush_hero_banner.png" alt="NIJOUSH" width="560" />

<p>
  <strong>An offline-first Android bedside copilot that stops dangerous double-dosing and missing pills when Indian patients move between home and hospital.</strong><br/>
  <strong>NIJOUSH</strong> = Telugu &amp; Kannada <em>Nija</em> (<strong>Truth</strong>) + <em>Oushadham / Oushadha</em> (<strong>Medicine</strong>) &nbsp;·&nbsp; Brand emblem: <a href="logo.png"><code>logo.png</code></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Track-HealthTech_%26_Wellness-0B3B49?style=flat-square" alt="Track: HealthTech & Wellness" />
  <img src="https://img.shields.io/badge/Tests-45%2F45_Passing-22B8B0?style=flat-square" alt="Tests: 45/45 Passing" />
  <img src="https://img.shields.io/badge/Privacy-100%25_Offline--First-0B3B49?style=flat-square" alt="100% Offline-First" />
  <img src="https://img.shields.io/badge/UI-Pure_White_Liquid_Glass-5C6B7A?style=flat-square" alt="Pure White Liquid Glass" />
  <img src="https://img.shields.io/badge/Stack-Android_Kotlin_%C2%B7_Compose_%C2%B7_LiteRT--LM-B86442?style=flat-square" alt="Android Kotlin Compose LiteRT-LM" />
</p>

<p>
  <a href="#1-the-problem--one-real-story">The Problem</a> &nbsp;·&nbsp;
  <a href="#2-why-existing-apps--normal-ai-fail">Why Others Fail</a> &nbsp;·&nbsp;
  <a href="#3-how-nijoush-works--5-simple-steps">How It Works</a> &nbsp;·&nbsp;
  <a href="#4-why-a-phone--iqoo-16-are-needed">Why Mobile &amp; iQOO 16</a> &nbsp;·&nbsp;
  <a href="#5-live-working-proof-of-concept--test-results">Live PoC &amp; Tests</a> &nbsp;·&nbsp;
  <a href="#6-safety-privacy--honest-limits">Safety &amp; Privacy</a> &nbsp;·&nbsp;
  <a href="#7-tech-stack--pure-white-liquid-glass-design">Tech &amp; Design</a> &nbsp;·&nbsp;
  <a href="#8-repository--knowledge-base-map">Repo Map</a>
</p>

</div>

---

> **Round 1 Build Progress:** The **Python Deterministic Diff Engine** (`18/18` pytest tests) and **FastAPI Zero-PHI Cloud Boost Backend** (`27/27` pytest tests) are **live-tested locally (45/45 tests passing)**. The **Native Android Kotlin / Jetpack Compose app** is a **statically verified scaffold** (`13` Kotlin JUnit tests included) ready for Round 2 APK compilation and iQOO 16 hardware demo.

---

## 1. The Problem — One Real Story

Meet **Ramesh Uncle**, a 68-year-old patient with high blood pressure, diabetes, low thyroid, Stage 3 kidney disease (`eGFR 48.0`), and a **Penicillin allergy**. He is being discharged from a 120-bed Indian hospital:

- **Home bag of 6 Indian pill strips:** He takes `Telma-AM` (BP), `Glycomet-GP2` (diabetes), `Thyronorm 50` (thyroid), `Ecosprin 75` (blood thinner), `Pan-D` (acidity), plus store-bought `Combiflam` for knee pain.
- **Hospital discharge sheet uses different brand names:** The ward pharmacy stocks `Tazloc-40` + `Amlong-5` instead of `Telma-AM`, `Pantocid-D` instead of `Pan-D`, and adds `Augmentin 625` for infection.
- **Hidden 2× BP double-dose:** `Telma-AM` is a 2-in-1 pill (`Telmisartan 40 mg + Amlodipine 5 mg`). `Tazloc-40` + `Amlong-5` are those exact same two chemicals split into two strips. Ramesh Uncle takes both at home and suffers a dangerous blood-pressure drop.
- **Missing thyroid pill:** `Thyronorm 50` (`Levothyroxine 50 mcg`) was accidentally left off the discharge sheet.
- **Hidden painkiller & allergy clash:** `Augmentin 625` contains `Amoxicillin` (unsafe with his Penicillin allergy), and daily `Combiflam` (`Ibuprofen`) clashes with `Ecosprin 75` (`Aspirin`) and his weak kidneys.

### Real Proof in India

- **NABH 6th Edition Mandate (`MOM.4-e`):** Indian accredited hospitals must formally compare home vs. hospital medicines at Admission, Transfer, and Discharge ([NABH](https://www.nabh.co)).
- **High Error Rates in Indian Wards:** A prospective Indian hospital study found **93%** of emergency/trauma patients had medication discrepancies at admission, with **39.07%** being unintentional omissions ([Domadiya et al., *Cureus*, Oct 2024 / PMC11560054](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC11560054/)).
- **Pharmacist Review Works, But Wards Lack Staff:** In an Indian elderly polypharmacy study of 430 patients, **36.04%** had baseline medication errors—and structured reconciliation cut errors by **95.5%** and drug interactions by **83.3%** ([Biswas et al., *Bengal Physician Journal*, Apr–Jun 2026](https://www.researchgate.net/publication/393275720_Exploring_the_Scope_and_Benefit_of_Medication_Reconciliation_among_Elderly_Patients_on_Polypharmacy_in_Outpatient_Setting)).
- **National Digital Scale:** India has **~69,364** registered hospitals ([PIB](https://pib.gov.in)) and **>6.3 lakh** health facilities in the ABDM ecosystem ([ABDM](https://abdm.gov.in)), yet mid-size 50–300 bed wards lack an offline bedside tool to decode **2,53,973+** Indian brand names.

---

## 2. Why Existing Apps & Normal AI Fail

- **Cloud AI Breaks Patient Privacy:** Sending raw prescription photos with patient names and phone numbers to public cloud chatbots violates India's **DPDP Act 2023 / Rules 2025** ([MeitY](https://www.meity.gov.in/)).
- **Normal LLMs Guess & Confabulate Drugs:** A 2026 scoping review of 94 AI medication studies found **97.9% (92/94)** stopped at reading text and only **2.1% (2/94)** actually compared discrepancies ([JMIR, May 2026](https://www.jmir.org/2026/1/e86760)). Single-shot LLMs invent fake doses or mix up home vs. discharge lists.
- **Indian Combo Pills Fool Text Matching:** In India, one extra letter changes the chemical (`Telma` vs. `Telma-AM` vs. `Telma-AMH`). Simple string matching cannot see that 1 home combo strip equals 2 separate hospital strips.

| Solution Category | Examples | Strengths | Why It Fails in 50–300 Bed Indian Wards |
| :--- | :--- | :--- | :--- |
| **Global EHR Tools** | [DrFirst](https://drfirst.com), [Synapse Medicine](https://synapse-medicine.com), [Goodly](https://goscribble.ai) | Strong US/EU pharmacy history & EHR links | No 2,53,973-brand Indian drug catalog; relies on US payer networks; cloud-only |
| **Indian Hospital Software** | [MocDoc](https://mocdoc.com), [KareXpert](https://karexpert.com), [CliniKite](https://clinikite.in) | Billing, OPD, ABDM & NABH record keeping | Heavy cloud ERP/HMS; not built for 60-second bedside scanning of torn home strips & OTC voice checks |
| **Consumer Strip Apps** | PillMate, MediLence | Simple pill alarms & basic strip scanning | Built for personal reminders; no 3-bucket hospital comparison, no nurse check, no NABH PDF |
| **Single-Shot LLM** | Public ChatGPT / Cloud Vision | Fluent summaries on clean text | Confabulates salts, leaks patient PHI to cloud, cannot verify against CDSCO banned lists |
| **NIJOUSH (Ours)** | **On-Device Android Copilot** | **Offline SQLite + Pure Code Diff + Local SLM** | **Built for Indian wards:** 2,53,973+ Indian brands, `<90%` nurse crop gate, NABH PDF + 5-language family audio |

---

## 3. How NIJOUSH Works — 5 Simple Steps

```mermaid
flowchart LR
    S1["1. Scan and Speak<br/>Home Strips, Voice OTC,<br/>Discharge Sheet"] --> S2["2. Read and Check<br/>ML Kit OCR + LiteRT-LM<br/>Under 90% Nurse Crop Gate"]
    S2 --> S3["3. Brand to Salts<br/>Offline SQLite FTS5<br/>253,973 Indian Brands"]
    S3 --> S4["4. Pure Code Diff<br/>Duplicates, Omissions,<br/>Allergies, Provenance"]
    S4 --> S5["5. Sign and Export<br/>Doctor Sign-Off, NABH PDF,<br/>5-Language Family Card"]
```

1. **Scan & Speak (30 sec):** The nurse scans home pill strips (`HOME`), records a quick 15-second OTC voice check (`VOICE`), scans the hospital sheet (`DISCHARGE`), and taps patient safety chips (`Penicillin Allergy`, `CKD`).
2. **Read & Double-Check:** Offline Google ML Kit OCR reads printed strips and sheets, while an on-device small model (`Gemma 4 E2B` via `LiteRT-LM`) structures the text. Any blurry or handwritten line under **90% confidence** pops up a zoomed crop for a **1-tap nurse check**—zero silent guessing.
3. **Break Brand Into Real Chemicals (No AI Guessing):** An offline SQLite FTS5 database built from **2,53,973 Indian brands** + **44 curated 3-/4-drug combos** + **18 CDSCO Section 26A banned FDCs** decomposes every brand into exact salts and strengths (normalizing `50 mcg` to `0.05 mg` so thyroid doses are never misread by 1,000×).
4. **Exact Comparison & Safety Check (Pure Code):** Deterministic Kotlin/Python code compares Home vs. Discharge salts to flag exact duplicates, 1-to-2 combo splits, missing chronic pills, allergy clashes, and 25 curated Tier-1 safety rules. A strict **Provenance Verifier** blocks any item not backed by the real database or scan.
5. **Doctor Sign-Off & Family Card (15 sec):** The resident doctor reviews 1–2 concise resolution checkboxes and signs off to export **(A) 1-Page NABH MOM Audit PDF + QR** and **(B) Visual Stop / Continue / Start Family Card + Spoken Audio** in Hindi, Telugu, Kannada, Tamil, and English.

> **Optional Zero-PHI GCP Cloud Boost:** NIJOUSH works 100% offline in Airplane Mode. When online, a nurse can optionally boost hard-to-read handwriting after the phone **strips patient name, phone, and Aadhaar locally** (`pii_redacted = true`) before calling Cloud Run + Vertex AI, or generate natural Cloud Neural TTS audio (auto-falling back to offline Android TTS).

---

## 4. Why a Phone & iQOO 16 Are Needed

- **Bedside Portability:** Ward nurses carry a phone from bed to bed where patients open plastic bags of 6–10 loose pill strips—no desktop cart can fit in cramped 50–300 bed wards.
- **Macro Camera Clarity:** Foil blister packs have tiny 6-point text and metallic glare; flagship smartphone optics capture crisp crops for accurate OCR.
- **100% Airplane-Mode Ward Privacy:** Hospital basements and older concrete wards have dead Wi-Fi zones; keeping the entire 5-stage pipeline on the phone guarantees zero downtime and zero patient data leaks.
- **Smooth 120Hz–165Hz Liquid Glass + Cool Thermals:** Native Kotlin, Jetpack Compose, and **Haze 2.2.0** GPU frosted glass run smoothly while **SQLite FTS5** resolves brands in `<5 ms` and **LiteRT-LM** runs only in short extraction bursts to stay under `<2.2 GB` peak RAM.

---

## 5. Live Working Proof-of-Concept & Test Results

Running [`poc/nijoush_diff_engine.py`](poc/nijoush_diff_engine.py) on Ramesh Uncle's case produces [`poc/sample_verified_output.json`](poc/sample_verified_output.json) (`nabh_ready: true`, `critical: 5`, `moderate: 1`, `info: 3`, `brand_switch_overlaps: 2`):

| Finding ID | Type | Severity | What NIJOUSH Caught | Provenance Source |
| :--- | :--- | :--- | :--- | :--- |
| `ALL_008` | `ALLERGY_CONFLICT` | `CRITICAL` | `Augmentin 625` (`Amoxicillin`) clashes with documented `Penicillin` allergy | `TIER1_RULE` |
| `BSW_002` | `BRAND_SWITCH_EQUIVALENCE` | `CRITICAL` | Home `Telma-AM` = Discharge `Tazloc-40` + `Amlong-5` (2× BP risk) | `DETERMINISTIC_DIFF` |
| `BSW_001` | `BRAND_SWITCH_EQUIVALENCE` | `CRITICAL` | Home `Pan-D` = Discharge `Pantocid-D` (2× Domperidone risk) | `DETERMINISTIC_DIFF` |
| `INT_007` | `SAFETY_INTERACTION` | `CRITICAL` | Voice OTC `Combiflam` (`Ibuprofen`) + Discharge `Ecosprin 75` (GI bleed) | `TIER1_RULE` |
| `COND_009` | `SAFETY_INTERACTION` | `CRITICAL` | Voice OTC `Combiflam` (`Ibuprofen`) unsafe in Stage 3 CKD (`eGFR 48.0`) | `TIER1_RULE` |
| `OMIT_005` | `OMITTED` | `MODERATE` | Chronic `Thyronorm 50` (`Levothyroxine 50 mcg`) missing at discharge | `DETERMINISTIC_DIFF` |
| `MAT_003` / `004` | `MATCHED` | `INFO` | `Glycomet-GP2` and `Ecosprin 75` continued unchanged | `DETERMINISTIC_DIFF` |
| `NEW_006` | `NEWLY_ADDED` | `INFO` | `Augmentin 625` newly started at discharge (flagged by `ALL_008`) | `DETERMINISTIC_DIFF` |

### Verified Test Suite Results

- **Python PoC (`poc/test_diff_engine.py`):** **18/18 passing** (`0.44s`) against `data/curated/demo_subset.db`.
- **FastAPI Zero-PHI Backend (`backend/test_main.py`):** **27/27 passing** (`1.68s`) — **45/45 total live tests passing**.
- **Android Kotlin Engine (`android/app/src/test/java/com/nijoush/app/MolecularDiffEngineTest.kt`):** **13 JUnit tests** ready for Gradle execution when Android SDK 36 is present.

```powershell
# 1. Run Python PoC & FastAPI Zero-PHI tests (45/45 passing)
$env:PYTEST_DISABLE_PLUGIN_AUTOLOAD = "1"
python -m pytest -v poc/test_diff_engine.py backend/test_main.py

# 2. Run the Ramesh Uncle CLI demo directly
python poc/nijoush_diff_engine.py

# 3. Optional: Build the full 2,53,973-brand Indian SQLite FTS5 database locally
python data/scripts/build_drug_db.py --build-full

# 4. Build Android APK & run 13 JUnit tests (requires Android SDK Platform 36)
cd android
.\gradlew :app:testDebugUnitTest :app:assembleDebug
```

---

## 6. Safety, Privacy & Honest Limits

- **Doctor Always Decides (CDSCO MDSW July 2026):** NIJOUSH is a human-in-the-loop documentation and cross-check copilot—it **never** prescribes, alters doses, or substitutes drugs autonomously ([CDSCO](https://cdsco.gov.in)).
- **Zero-PHI Offline Default (DPDP Act 2023 / Rules 2025):** All patient sessions stay on the ward phone; optional cloud calls strip names, mobile numbers, and Aadhaar numbers locally first and are rejected with `HTTP 400` if unredacted ([MeitY](https://www.meity.gov.in/)).
- **No Guessing on Blurry Handwriting:** Tokens below **90% OCR confidence** block NABH sign-off until a nurse confirms the exact cropped image in 1 tap.
- **Tier-1 Alerts Only:** To prevent alert fatigue in busy wards, only high-severity interactions, allergies, brand duplicates, omissions, and CDSCO bans surface as action flags.

---

## 7. Tech Stack & Pure White Liquid-Glass Design

| Layer | Technology / Token |
| :--- | :--- |
| **Android App** | Kotlin `2.4.21`, Jetpack Compose BOM `2025.12.00`, Material 3, CameraX, Gradle `9.3.1` / AGP `9.1.1` |
| **Liquid-Glass UI** | `dev.chrisbanes.haze:haze` / `haze-blur` / `haze-glass` (`2.2.0`) — **100% Pure White Theme only** |
| **On-Device AI & OCR** | Google ML Kit Document Scanner `16.0.0`, Text Recognition `16.0.1`, `LiteRT-LM` `0.19.1` (external weights) |
| **Drug Database** | SQLite FTS5 (`unicode61`) + MIT [Indian Medicine Dataset](https://github.com/junioralive/Indian-Medicine-Dataset) (`2,53,973` brands) |
| **Optional Cloud Boost** | Python FastAPI on Google Cloud Run, Vertex AI (`Gemini 3.8 Flash` / `3.5 Flash-Lite`), Cloud TTS (`Neural2`/`Chirp`) |
| **Color Palette** | Porcelain `#F7F9FB` / `#FFFFFF` · Obsidian `#0D141C` · Slate `#5C6B7A` · Petrol `#0B3B49` · Aqua `#22B8B0` · Bronze `#B86442` · Crimson `#D92D4B` · Amber `#C97A10` |
| **Typography** | `Space Grotesk` (Display) · `Inter` (Clinical UI) · `JetBrains Mono` (Salts, `mg`/`mcg` dosages, tags) |

---

## 8. Repository & Knowledge Base Map

| Path | Purpose |
| :--- | :--- |
| [assets/nijoush_hero_banner.png](assets/nijoush_hero_banner.png) & [logo.png](logo.png) | 3D White Liquid-Glass hero banner & original brand emblem |
| [docs/01_PROBLEM_AND_CLINICAL_EVIDENCE.md](docs/01_PROBLEM_AND_CLINICAL_EVIDENCE.md) | Ramesh Uncle case, NABH 6th Ed MOM mandate, verified Indian studies |
| [docs/02_MARKET_AND_COMPETITOR_RESEARCH.md](docs/02_MARKET_AND_COMPETITOR_RESEARCH.md) | Hospital sizing, competitor matrix, why single-shot LLMs fail |
| [docs/03_PRODUCT_SPEC_AND_FEATURES.md](docs/03_PRODUCT_SPEC_AND_FEATURES.md) | 8 MVP features, 4 scope guardrails, 60-second bedside workflow |
| [docs/04_SYSTEM_ARCHITECTURE.md](docs/04_SYSTEM_ARCHITECTURE.md) | 5-stage pipeline, RAM/thermal budgets, 4 Mermaid architecture diagrams |
| [docs/05_DESIGN_SYSTEM_WHITE_LIQUID_GLASS.md](docs/05_DESIGN_SYSTEM_WHITE_LIQUID_GLASS.md) | Complete Pure White Liquid-Glass color, blur, rim, and font tokens |
| [docs/06_SAFETY_AND_REGULATORY_GUARDRAILS.md](docs/06_SAFETY_AND_REGULATORY_GUARDRAILS.md) | CDSCO MDSW (July 2026), DPDP Act 2023/2025, `<90%` confidence gate |
| [docs/07_RUBRIC_EVIDENCE_MAP.md](docs/07_RUBRIC_EVIDENCE_MAP.md) | Direct mapping to Innovation, Mobile Relevance, Feasibility & Impact (25% each) |
| [data/scripts/build_drug_db.py](data/scripts/build_drug_db.py) & [data/curated/](data/curated/) | Reproducible 2,53,973-brand FTS5 builder, 44 FDCs, 18 CDSCO bans, 25 safety rules |
| [poc/nijoush_diff_engine.py](poc/nijoush_diff_engine.py) & [poc/test_diff_engine.py](poc/test_diff_engine.py) | Live Python deterministic diff engine, 18 tests & [sample_verified_output.json](poc/sample_verified_output.json) |
| [android/](android/) | Native Kotlin + Jetpack Compose White Liquid-Glass app scaffold (46 files) |
| [backend/](backend/) | Zero-PHI FastAPI Cloud Run skeleton (`main.py`, `Dockerfile`, 27 passing tests) |

---

## 9. Who Uses It & Business Path

- **Built for 50–300 Bed NABH-Focused Hospitals:** Gives lean ward nurses and junior resident doctors a 60-second bedside safety check without needing expensive enterprise IT.
- **Zero-IT Day-One Start:** Hospitals start immediately with printed/QR **NABH MOM PDFs** on ward phones—zero HL7/FHIR integration delay.
- **Scale Path:** Expand from ward SaaS subscriptions into an embedded **Offline MedRec SDK** for Indian HMS/ABDM vendors and metered **Zero-PHI Cloud Handwriting & Audio** add-ons.
