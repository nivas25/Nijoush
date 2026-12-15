# 06. Safety & Regulatory Guardrails

> **Scope**: Regulatory alignment with **CDSCO MDSW Guidance (July 21, 2026)**, **DPDP Act 2023 / DPDP Rules 2025 (notified November 14, 2025)**, **ABDM Health Data Management (HDM) Policy**, and NIJOUSH's **`<90%` Confidence Nurse Gate** + **`ProvenanceFactVerifier`** architecture.

---

## 1. CDSCO Medical Device Software (MDSW) Scope Boundaries

On **July 21, 2026**, the Central Drugs Standard Control Organisation (CDSCO) released the ***Guidance Document on Medical Device Software (MDSW)*** (`CDSCO/MD/GD/MDSW/01/2026`) operationalizing the **Drugs and Cosmetics Act, 1940** and **Medical Devices Rules, 2017 (MDR-2017)**.

| Regulatory Dimension | CDSCO MDSW (`CDSCO/MD/GD/MDSW/01/2026`) Requirement | How NIJOUSH Conforms by Design | Primary Source, Date & URL |
| :--- | :--- | :--- | :--- |
| **Intended Use Boundary** | Software with an explicit medical diagnostic/therapeutic purpose is regulated as **MDSW (Class A–D)**; administrative EHR/documentation utilities without autonomous clinical decisions sit outside MDR-2017 scope. | NIJOUSH is architected strictly as a **human-in-the-loop clinical documentation & deterministic cross-check copilot**. It performs **zero autonomous prescribing**, **zero automated dose calculation**, and **zero therapeutic substitution**—every reconciliation output is a draft requiring explicit RMO/physician sign-off (`DoctorSignOffScreen`). | CDSCO Official Portal (`cdsco.gov.in`, Guidance `CDSCO/MD/GD/MDSW/01/2026`, July 21, 2026): https://cdsco.gov.in |
| **Risk Mitigation & Human Oversight** | Clinical software driving decisions in moderate/critical conditions requires documented risk management (**ISO 14971**), lifecycle controls (**IEC 62304**), and usability validation. | NIJOUSH enforces deterministic `ProvenanceFactVerifier` blocking (`UNVERIFIED_BLOCKED`), `<90%` OCR human confirmation gating, and transparent rule provenance (`TIER1_RULE` / `CDSCO_BANNED_LIST`) so clinicians inspect the exact source rule rather than opaque AI scores. | CDSCO MDSW Framework (`cdsco.gov.in`, July 21, 2026): https://cdsco.gov.in |
| **SBOM & Cybersecurity** | Mandates Software Bill of Materials (SBOM) transparency, vulnerability monitoring, and strict data protection. | NIJOUSH maintains pinned Maven coordinates in `gradle/libs.versions.toml` and `backend/requirements.txt`, zero hardcoded secrets, offline SQLite isolation, and zero-PHI cloud validation. | CDSCO MDSW Framework (`cdsco.gov.in`): https://cdsco.gov.in |
| **Commercial Licensing Readiness** | If future clinical deployment positions NIJOUSH as Class A/B MDSW Clinical Decision Support, registration proceeds via **CDSCO Medical Devices Online Portal** (`cdscomdonline.gov.in`) and test licenses via **NSWS**. | Modular separation (`domain/engine/` deterministic core + `ProvenanceFactVerifier`) provides a clean audit trail for IEC 62304 / ISO 14971 technical documentation prior to hospital pilot trials. | CDSCO (`cdsco.gov.in`): https://cdsco.gov.in |

---

## 2. DPDP Act 2023, DPDP Rules 2025 & ABDM Privacy Architecture

Following the **Digital Personal Data Protection (DPDP) Act, 2023**, MeitY notified the **DPDP Rules, 2025** on **November 14, 2025** (establishing consent notices, data fiduciary obligations, and phased enforcement). Alongside the **ABDM Health Data Management (HDM) Policy**, health data must remain federated, consent-driven, and minimally exposed.

| Privacy Principle | Legal / Policy Basis | NIJOUSH Technical Enforcement | Primary Source, Date & URL |
| :--- | :--- | :--- | :--- |
| **Offline-First Local Processing** | **DPDP Act 2023 / Rules 2025** (Data minimization & storage limitation) + **ABDM HDM Policy** (Federated local storage). | By default, **100% of OCR, FTS5 lookup, LiteRT-LM normalization, Molecular Diff, and PDF generation run locally on the ward device**. Zero patient data touches external servers in offline mode. | MeitY Official Portal (`meity.gov.in`, DPDP Rules 2025 notified Nov 14, 2025): https://www.meity.gov.in/ ; PIB: https://pib.gov.in ; ABDM HDM Policy (`abdm.gov.in`): https://abdm.gov.in |
| **Zero-PHI Cloud Redaction Gate** | **DPDP Rules 2025** (Personal data protection & breach minimization). | Before optional GCP Cloud Boost (`/v1/handwriting-boost` or `/v1/patient-audio`), Android `PiiRedactor.kt` strips patient names, UHID/MRN, Indian mobile numbers (`(?:\+91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}`), and 12-digit Aadhaar-like numbers (`\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b`). Cloud Run FastAPI **hard-rejects (`HTTP 400`)** any payload with `pii_redacted = false` or regex-matched PII. | MeitY (`meity.gov.in`): https://www.meity.gov.in/ |
| **No Cloud Image or PHI Retention** | **DPDP Act 2023** (Purpose limitation & retention bounds). | Cloud Run stateless gateway processes only cropped single-line drug images in memory, logs zero image bytes or PHI, and stores nothing in cloud databases. | Verified in `backend/main.py` & `backend/test_main.py` |
| **Ward Alias Isolation** | Hospital ward operational privacy. | Local `ReconciliationSession` uses de-identified ward bed aliases (e.g., `"Bed-14 / Male 68y"`) rather than cloud-synced identity graphs. | Verified in `SPEC.md` Section 3.3 & `Models.kt` |

---

## 3. Clinical Safety Gates & Anti-Hallucination Policy

### Gate 1: `<90%` OCR Token Confidence Policy
- **Rule**: Any medication item extracted via CameraX / ML Kit OCR with `ocr_confidence < 0.90` and `nurse_confirmed == false` sets `requires_nurse_confirmation = true`.
- **UI Enforcement**:
  - `ConfidenceCropModal.kt` displays **only the cropped prescription/strip line image** alongside the top SQLite FTS5 brand candidates (e.g., `Thyronorm 50 mcg` vs `Thyronorm 50` / `Thyrox 50`).
  - The ward nurse must confirm or edit the brand/strength in **1 tap** before reconciliation sign-off unlocks.
- **NABH Sign-Off Lock**: `ReconciliationResult.nabh_ready` evaluates strictly to `true` **if and only if**:
  - `summary_counts.needs_nurse_confirmation == 0`, **AND**
  - `summary_counts.unresolved_brands == 0` (every unresolved item manually resolved or acknowledged by clinician).

### Gate 2: Deterministic Salt & Unit Normalization (`mcg` vs `mg`)
- **Defect Class Eliminated**: Misinterpreting microgram thyroid/hormone/cardiac doses (`Thyronorm 50 mcg`) as `50 mg` (a **1,000x overdose**).
- **Enforcement**: Both Python (`poc/nijoush_diff_engine.py`) and Kotlin (`BrandSaltCanonicalizer.kt`) normalize weight-based strengths to exact milligrams (`50 mcg` -> `strength_mg: 0.05`, `unit: "mcg"`, `display_strength: "50 mcg"`), while preserving `display_strength` for UI and PDF rendering.

### Gate 3: `ProvenanceFactVerifier` (Zero-Confabulation Firewall)
- **Rule**: No AI-generated (`LiteRT-LM` or `Vertex AI`) drug name, salt, interaction, or regulatory ban may surface as clinical advice without deterministic verification.
- **Enforcement**:
  - Every item/finding must resolve to an exact row in `drugs` (`SQLITE_DRUG_DB`), `banned_fdcs` (`CDSCO_BANNED_LIST`), `tier1_safety_rules.json` (`TIER1_RULE`), or set-algebra comparison (`DETERMINISTIC_DIFF`).
  - Any ungrounded claim receives `provenance.verified = false`, `source_type = "UNVERIFIED_BLOCKED"`, and is **blocked** from clinical recommendations.

### Gate 4: CDSCO Section 26A Banned FDC Interception
- Cross-checks canonical sorted salt keys (`canonical_salts_key`) against verified August 2024 / legacy CDSCO Section 26A prohibitions (`cdsco_banned_fdcs_curated.csv`), emitting a `CRITICAL` Rose-Crimson (`#D92D4B`) `BANNED_FDC_ALERT` with exact Gazette notification reference.

---

## 4. Primary Source Index

| Source Name | Date | Verified URL |
| :--- | :--- | :--- |
| CDSCO — Guidance Document on Medical Device Software (`CDSCO/MD/GD/MDSW/01/2026`) | July 21, 2026 | https://cdsco.gov.in |
| MeitY — Digital Personal Data Protection Rules, 2025 | Nov 14, 2025 | https://www.meity.gov.in/ |
| PIB — DPDP Rules 2025 Operationalization Release | Nov 14, 2025 | https://pib.gov.in |
| ABDM — Health Data Management (HDM) Policy | Accessed Dec 15, 2026 | https://abdm.gov.in |
| PIB — CDSCO Section 26A Ban on 156 FDCs | Aug 2024 | https://pib.gov.in |
