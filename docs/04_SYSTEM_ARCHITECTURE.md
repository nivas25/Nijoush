# 04. System Architecture

> **Scope**: Deep technical specification of NIJOUSH's **5-Stage Orchestrated On-Device Pipeline** + **Optional Zero-PHI GCP Cloud Boost**, flagship hardware budgets (**iQOO 16 + HackTracker** telemetry alignment), and **4 GitHub-renderable Mermaid diagrams**.

---

## 1. Architectural Principles

1. **Deterministic Core, Bounded AI Periphery**: AI (`ML Kit`, `LiteRT-LM`, optional `Vertex AI`) is restricted strictly to **perception and string normalization**. All clinical diffing, FDC splitting detection, allergy matching, interaction checks, and CDSCO Section 26A screening execute deterministically in Kotlin/Python against local SQLite FTS5 and curated rules.
2. **Zero-PHI by Construction**: Patient identity, mobile numbers, Aadhaar numbers, and UHIDs never leave the Android device. Optional cloud calls transmit **only** scrubbed single-line drug image crops (`pii_redacted = true`) or de-identified generic regimen summaries for TTS.
3. **External Model Loading (No APK Bloat)**: `.litertlm` weights are **never** bundled inside `android/app/src/main/assets/`. `LiteRtSlmManager.kt` loads weights from external app storage (`getExternalFilesDir("models")`) on a single-thread background executor (`Dispatchers.IO.limitedParallelism(1)`).

---

## 2. The 5-Stage Orchestrated Pipeline

| Stage | Component & Verified Libraries | Execution Location | Responsibility & Failure Safeguard |
| :--- | :--- | :--- | :--- |
| **Stage 1: Multi-Bucket Bedside Capture** | `CameraX 1.7.0`, `play-services-mlkit-document-scanner:16.0.0`, `mlkit:text-recognition:16.0.1`, Android Speech Input | **100% On-Device** | Captures `HOME` (strips/bottles), `VOICE` (OTC self-meds), and `DISCHARGE` (printed/handwritten sheets) with per-token OCR confidence scores. |
| **Stage 2: Confidence Gate & Zero-PHI Redaction** | `ConfidenceCropModal.kt`, `PiiRedactor.kt` | **100% On-Device** | Any item with `ocr_confidence < 0.90` sets `requires_nurse_confirmation = true`, blocking `nabh_ready` until nurse 1-tap confirms on the cropped image. `PiiRedactor` strips names, Indian mobile regex, and 12-digit Aadhaar regex before any optional cloud boost. |
| **Stage 3: Hybrid Brand/Sig Normalization** | Primary: `com.google.ai.edge.litertlm:litertlm-android:0.19.1` (`Backend.GPU` / `Backend.CPU`)<br>Optional Boost: Cloud Run FastAPI -> Vertex AI `gemini-3.8-flash` / `gemini-3.5-flash-lite` | **On-Device Default** *(Optional Zero-PHI Cloud)* | Extracts structured `{brand_query, dose_text, frequency_per_day}` from noisy OCR text or cropped drug line. Cannot emit salts or clinical advice directly. |
| **Stage 4: Deterministic FTS5 & Molecular Diff** | `SQLiteOpenHelper` (`demo_subset.db` / `nijoush_india_drugs.db` FTS5 + BM25), `BrandSaltCanonicalizer`, `MolecularDiffEngine`, `tier1_safety_rules.json` | **100% On-Device** | Sanitizes FTS5 queries (prevents `-` in `Telma-AM` acting as NOT), expands 1/2/3/4-drug FDCs into `SaltComponent` (`50 mcg` -> `0.05 mg`), evaluates `DISCHARGE ∪ VOICE` safety rules & `HOME` vs `DISCHARGE` transitions (`BRAND_SWITCH_EQUIVALENCE`, `OMITTED`, `ALLERGY_CONFLICT`, etc.). |
| **Stage 5: Provenance Fact-Verifier & Export** | `ProvenanceFactVerifier`, `android.graphics.pdf.PdfDocument`, `VernacularAudioSpeaker` (Cloud TTS `Neural2`/`Chirp` + offline `Android TTS`) | **On-Device Default** *(Optional Cloud TTS)* | Verifies every finding against `drugs`, `banned_fdcs`, or `tier1_safety_rules.json` (blocking ungrounded items as `UNVERIFIED_BLOCKED`); exports NABH MOM PDF and 5-language audio (`hi-IN`, `te-IN`, `kn-IN`, `ta-IN`, `en-IN`). |

---

## 3. Target Hardware Budgets (iQOO 16 Flagship & Mid-Range Fallback)

### Verified Target Hardware Baseline
Live verification (`fonearena.com`, `iqoo.com`, `reskilll.com`, Dec 2026) confirms the **iQOO 16** (official hackathon target device for the Dec 26–27, 2026 Bengaluru Grand Finale, India launch Jan 7, 2027) pairs a **Qualcomm Snapdragon 8 Elite Extreme Gen 6** (2nm) + Q4 supercomputing chip with **12 GB / 16 GB LPDDR5X Ultra Pro RAM**, **UFS 4.1 storage**, **8,300–8,400 mAh** battery, and **50 MP OIS triple camera**.

### Engineering Resource & Latency Budgets *(Design Targets — Not Yet Clinically Benchmarked)*

| Pipeline Layer | RAM Budget | Target Latency (iQOO 16) | Thermal / Battery Budget | Offline Fallback Behavior |
| :--- | :--- | :--- | :--- | :--- |
| **Android App + Compose + Haze 2 UI** | `~140–180 MB` | `< 16.6 ms` frame time (`60/120 Hz`) | Minimal GPU blur overhead via bounded `HazeState` regions | Pure White surface fallback if GPU blur disabled |
| **ML Kit Doc Scanner + OCR v2** | `~90–130 MB` *(transient)* | `250–600 ms` per page | CameraX lifecycle-bound; released immediately after capture | Manual text entry fallback |
| **SQLite FTS5 (`nijoush_india_drugs.db` / `demo_subset.db`)** | `~15–35 MB` page cache | `< 25 ms` for 12-item batch lookup | Negligible (<0.1% battery/session) | Built-in `demo_subset.db` (`< 5 MB`) always shipped in assets |
| **LiteRT-LM On-Device SLM** *(optional external `.litertlm`)* | `~1.2–2.2 GB` *(4-bit quantized)* | `400–1,100 ms` per ambiguous line | Single-thread executor prevents multi-core thermal throttling; auto-unloads after idle timeout | Deterministic regex + FTS5 fuzzy matching runs with `0 MB` SLM RAM |
| **End-to-End 12-Drug Ward Reconciliation** | **Peak `< 2.6 GB`** *(fits easily in 12–16 GB RAM)* | **`< 3.5 sec` compute** inside 60s bedside workflow | `< 1.5°C` skin delta over 10 consecutive ward discharges | 100% functional without network |

### HackTracker Telemetry Alignment
For the **iQOO Builders Cup – India Edition**, **HackTracker** evaluates real hardware utilization directly from device telemetry (`reskilll.com`). NIJOUSH exercises authentic mobile sensors and accelerators cleanly:
- **Camera + ML Kit Pipeline**: Live strip & discharge document scanning via CameraX (`BedsideCaptureScreen`).
- **On-Device Speech / Audio**: Voice OTC intake (`VOICE` bucket) + 5-language `TextToSpeech` playback (`FamilyCardScreen`).
- **On-Device Compute**: Local SQLite FTS5 + deterministic Kotlin diff engine + external `LiteRT-LM` NPU/GPU inference (`LiteRtSlmManager`).

---

## 4. Architecture Diagrams (GitHub-Renderable Mermaid)

### Diagram 1: High-Level Hybrid On-Device & Optional Zero-PHI GCP Cloud Architecture

```mermaid
flowchart TB
    subgraph DeviceLayer["On-Device Android Client - 100pct Offline-First"]
        CAM["CameraX and ML Kit Doc Scanner"]
        VOICE["Voice OTC Input - Patient and Family"]
        OCR["ML Kit Text Recognition v2"]
        GATE["Nurse Confidence Gate under 90pct"]
        PII["Local PiiRedactor - Strips Name Phone Aadhaar"]
        SLM["LiteRT-LM Single-Thread Executor - External Storage"]
        FTS["SQLite FTS5 DB - 253k Indian Brands and FDCs"]
        DIFF["Deterministic MolecularDiffEngine and Tier1 Rules"]
        VER["ProvenanceFactVerifier - Blocks Ungrounded Claims"]
        PDF["Native PdfDocument - NABH MOM Audit PDF"]
        TTSL["Android TextToSpeech - 5 Indian Languages"]
    end

    subgraph CloudLayer["Optional Zero-PHI GCP Cloud Boost"]
        CR["Cloud Run FastAPI Gateway - Enforces pii_redacted true"]
        VTX["Vertex AI - gemini-3.8-flash and gemini-3.5-flash-lite"]
        CTTS["GCP Cloud TTS - Neural2 and Chirp"]
    end

    CAM --> OCR
    OCR --> GATE
    VOICE --> DIFF
    GATE -->|Confidence at least 90pct or Confirmed| FTS
    GATE -->|Optional Ambiguous Crop Boost| PII
    PII -->|Zero-PHI Cropped Drug Line| CR
    CR --> VTX
    VTX --> VER
    GATE -->|Offline Normalization| SLM
    SLM --> VER
    VER --> FTS
    FTS --> DIFF
    DIFF --> VER
    VER --> PDF
    VER --> TTSL
    VER -->|Optional High-Clarity Audio| CR
    CR --> CTTS
```

---

### Diagram 2: 5-Stage Orchestrated Pipeline & Anti-Hallucination Sequence

```mermaid
sequenceDiagram
    autonumber
    actor Nurse as Ward Nurse
    participant UI as BedsideCapture and Review UI
    participant OCR as ML Kit OCR and PiiRedactor
    participant SLM as LiteRT-LM or Vertex AI
    participant DB as SQLite FTS5 and Tier1 Rules
    participant Diff as MolecularDiffEngine
    participant Ver as ProvenanceFactVerifier
    actor Doctor as Junior Resident Doctor

    Nurse->>UI: Scan HOME strips, record VOICE OTC, scan DISCHARGE sheet
    UI->>OCR: Extract lines and token confidence scores
    alt Any token confidence under 0.90
        OCR-->>UI: Flag requires_nurse_confirmation = true
        UI-->>Nurse: Open ConfidenceCropModal with cropped image
        Nurse->>UI: 1-tap confirm or trigger Zero-PHI Cloud Boost
        opt Optional Zero-PHI Cloud Boost enabled
            UI->>OCR: Run PiiRedactor regex check
            OCR->>SLM: Send cropped line image with pii_redacted = true
            SLM-->>UI: Return candidate drug string
        end
    end
    UI->>DB: Sanitized FTS5 MATCH + Triple FDC + CDSCO Banned check
    DB-->>Diff: Return canonical SaltComponent list in mg
    Diff->>DB: Evaluate Tier1 rules across DISCHARGE union VOICE
    Diff->>Diff: Compare HOME vs DISCHARGE transitions
    Diff->>Ver: Verify every finding and any AI candidate
    alt Grounded in SQLite DB or Curated Rules
        Ver-->>UI: Emit Provenance verified = true
    else Ungrounded AI claim
        Ver-->>UI: Block output as UNVERIFIED_BLOCKED
    end
    UI-->>Doctor: Display Rose-Crimson and Amber cards on White Liquid-Glass
    Doctor->>UI: Review flags and Sign Off
    UI-->>Nurse: Export NABH MOM PDF + Play 5-language Family Audio
```

---

### Diagram 3: Offline SQLite FTS5 Drug & Reconciliation Schema

```mermaid
erDiagram
    DB_METADATA {
        text key PK
        text value
    }
    DRUGS {
        int id PK
        text brand_name
        text normalized_brand
        text manufacturer
        real price_inr
        int is_discontinued
        text dosage_form
        text pack_size_label
        text salts_json
        text salts_display
        int salt_count
        int is_banned_fdc
        text ban_notification_ref
        text source_provenance
    }
    DRUGS_FTS {
        text brand_name
        text normalized_brand
        text salts_display
        text manufacturer
    }
    BANNED_FDCS {
        int id PK
        text fdc_combination
        text canonical_salts_key
        text gazette_notification
        text ban_date
        text reason
        text source_url
    }
    RECONCILIATION_SESSION {
        text session_id PK
        text patient_alias
        int age_years
        text sex
        real egfr_ml_min
        text allergies_json
        text conditions_json
        int nabh_ready
        text created_at_utc
    }
    CAPTURED_MED_ITEM {
        text item_id PK
        text session_id FK
        int matched_drug_id FK
        text bucket
        text brand_query
        real frequency_per_day
        real ocr_confidence
        int nurse_confirmed
        text crop_ref
    }
    DIFF_FINDING {
        text finding_id PK
        text session_id FK
        text finding_type
        text severity
        text ui_color_token
        text title
        text provenance_source_type
        int provenance_verified
    }

    DRUGS ||--o{ DRUGS_FTS : "indexed_by_fts5"
    DRUGS ||--o{ CAPTURED_MED_ITEM : "resolves_to"
    BANNED_FDCS ||--o{ DIFF_FINDING : "triggers_section_26a_alert"
    RECONCILIATION_SESSION ||--|{ CAPTURED_MED_ITEM : "contains"
    RECONCILIATION_SESSION ||--o{ DIFF_FINDING : "produces"
```

---

### Diagram 4: UI Navigation & Bedside 60-Second Flow

```mermaid
flowchart LR
    S1["1. DashboardScreen - Ward Bed Queue and Quick Start"]
    S2["2. BedsideCaptureScreen - HOME VOICE DISCHARGE Buckets"]
    S3["3. ConfidenceCropModal - 1-Tap Gate under 90pct"]
    S4["4. ReconciliationReviewScreen - Molecular Diff Cards"]
    S5["5. DoctorSignOffScreen - RMO Review and NABH PDF"]
    S6["6. FamilyCardScreen - STOP START Card and 5-Lang Audio"]

    S1 -->|"0-10s Select Bed and Allergies"| S2
    S2 -->|"Token Confidence under 0.90"| S3
    S3 -->|"Nurse 1-Tap Confirmed"| S4
    S2 -->|"All Tokens at least 0.90"| S4
    S4 -->|"30-45s Review Critical and Amber Flags"| S5
    S5 -->|"45-60s Doctor Sign-Off and Export PDF"| S6
```

---

## 5. Primary Technical Source Index

| Component / Spec | Verified Source / Coordinate | Date | URL |
| :--- | :--- | :--- | :--- |
| iQOO 16 Flagship Specifications | FoneArena / iQOO India Official | Dec 2026 | https://www.fonearena.com |
| iQOO Builders Cup & HackTracker | Reskilll Official Competition Portal | Dec 2026 | https://reskilll.com |
| Haze 2 (`dev.chrisbanes.haze:2.2.0`) | Chris Banes / GitHub Haze | Verified Dec 15, 2026 | https://github.com/chrisbanes/haze |
| LiteRT-LM (`litertlm-android:0.19.1`) | Google AI Edge / Maven | Verified Dec 15, 2026 | https://ai.google.dev/edge |
| Vertex AI `gemini-3.8-flash` & `gemini-3.5-flash-lite` | Google Cloud Vertex AI Docs | Verified Dec 15, 2026 | https://cloud.google.com/vertex-ai |
| Indian Medicine Dataset (253,973 SKUs) | `junioralive/Indian-Medicine-Dataset` (MIT) | Verified Dec 15, 2026 | https://github.com/junioralive/Indian-Medicine-Dataset |
