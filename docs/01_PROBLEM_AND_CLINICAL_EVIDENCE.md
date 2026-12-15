# 01. Problem & Clinical Evidence

> **Scope**: Real-world Indian hospital ward case study (**Ramesh Uncle**), NABH 6th Edition Medication Reconciliation (MOM) mandate, verified Indian clinical discrepancy statistics (2024–2026), and root causes of manual reconciliation failure.

---

## 1. The Clinical Reality: "Ramesh Uncle" Ward Case Study

In a mid-size 120-bed Indian hospital, **Ramesh Uncle** (68-year-old Male; **Known Allergy**: `Penicillin`; **Chronic Conditions**: Hypertension, Type 2 Diabetes Mellitus, Hypothyroidism, Stage 3 CKD with `eGFR = 48.0 mL/min/1.73m²`) is admitted for an acute urinary/soft-tissue infection and prepared for discharge after stabilization.

Between admission, specialist consults, unmentioned over-the-counter (OTC) self-medication, and ward discharge handwriting, his three real-world medication streams collide:

| Medication Stream | Captured Drugs | Active Salts & Strengths | Frequency |
| :--- | :--- | :--- | :--- |
| **Bucket 1: HOME (Chronic Pre-Admission)** | 1. `Telma-AM`<br>2. `Glycomet-GP2`<br>3. `Thyronorm 50`<br>4. `Ecosprin 75`<br>5. `Pan-D` | 1. Telmisartan 40 mg + Amlodipine 5 mg<br>2. Glimepiride 2 mg + Metformin 500 mg<br>3. Levothyroxine 50 mcg<br>4. Aspirin 75 mg<br>5. Pantoprazole 40 mg + Domperidone 30 mg | OD<br>OD<br>OD<br>OD<br>OD |
| **Bucket 2: VOICE (Patient/Family OTC)** | 6. `Combiflam` *(taken daily for knee pain)* | 6. Ibuprofen 400 mg + Paracetamol 325 mg | BD |
| **Bucket 3: DISCHARGE (New Ward Summary)** | 7. `Augmentin 625`<br>8. `Tazloc-40`<br>9. `Amlong-5`<br>10. `Glycomet-GP2`<br>11. `Ecosprin 75`<br>12. `Pantocid-D` | 7. Amoxicillin 500 mg + Clavulanic Acid 125 mg<br>8. Telmisartan 40 mg<br>9. Amlodipine 5 mg<br>10. Glimepiride 2 mg + Metformin 500 mg<br>11. Aspirin 75 mg<br>12. Pantoprazole 40 mg + Domperidone 30 mg | BD<br>OD<br>OD<br>OD<br>OD<br>OD |

### Six Clinical Hazards Caught Immediately by NIJOUSH

1. **`ALLERGY_CONFLICT` (`CRITICAL` / `#D92D4B`)**: `Augmentin 625` contains **Amoxicillin** (aminopenicillin), conflicting directly with Ramesh Uncle's documented **Penicillin** allergy.
2. **`SAFETY_INTERACTION` (`CRITICAL` / `#D92D4B`)**: Unstopped OTC `Combiflam` (**Ibuprofen** 400 mg BD) co-ingested with discharge `Ecosprin 75` (**Aspirin** 75 mg) triggers severe **NSAID + Antiplatelet GI bleeding risk**, antagonizes Aspirin's cardioprotective antiplatelet effect, and adds **CKD + NSAID nephrotoxicity** risk at `eGFR 48.0 mL/min`.
3. **`BRAND_SWITCH_EQUIVALENCE` — FDC Split (`CRITICAL` / `#D92D4B` or `#C97A10`)**: Hospital formulary replaced home 2-drug FDC `Telma-AM` with two separate single-salt brands (`Tazloc-40` + `Amlong-5` = exact same Telmisartan 40 mg + Amlodipine 5 mg). Without explicit brand-equivalence counseling, elderly patients routinely take **both** the old home strip and the new discharge strips—causing silent **2x hypotension**.
4. **`BRAND_SWITCH_EQUIVALENCE` — 1-to-1 Brand Swap (`MODERATE` / `#C97A10`)**: Home `Pan-D` was swapped to hospital-stocked `Pantocid-D` (identical Pantoprazole 40 mg + Domperidone 30 mg), risking **2x Domperidone QT-prolongation** if unflagged.
5. **`OMITTED` (`MODERATE` / `#C97A10`)**: `Thyronorm 50` (**Levothyroxine 50 mcg**) was unintentionally dropped from the discharge summary—a classic chronic-disease omission error across Indian ward handovers.
6. **`MATCHED` & `NEWLY_ADDED` (`INFO` / `#22B8B0`)**: `Glycomet-GP2` and `Ecosprin 75` are cleanly reconciled (`MATCHED`), while `Augmentin 625` is flagged as `NEWLY_ADDED` blocked by the allergy check.

---

## 2. Regulatory Mandate: NABH 6th Edition & National Frameworks

Indian hospitals seeking or renewing accreditation under the **National Accreditation Board for Hospitals & Healthcare Providers (NABH) 6th Edition Standards for Hospitals** face strict medication reconciliation audit gates:

| Regulatory Body / Standard | Specific Mandate | Ward-Level Operational Requirement | Primary Source, Date & URL |
| :--- | :--- | :--- | :--- |
| **NABH 6th Edition — Chapter 3 (MOM)** | **Management of Medication (MOM.4 / MOM.4-e)**: Safe and rational prescription requiring formal medication reconciliation at all care transitions. | Reconcile home medications against inpatient orders at **Admission**, **Inter-Unit Transfer**, and **Discharge**; cross-check drug allergies and ADRs; maintain signed audit documentation. | NABH Official Standards Portal (`nabh.co`, 6th Edition Standards): https://www.nabh.co |
| **NABH 6th Edition — AAC Linkage** | **Access, Assessment, and Continuity of Care (`AAC.4.a`)**: Initial assessment must capture pre-existing chronic treatments. | RMOs and ward nurses must document chronic hypertension, diabetes, and thyroid medications at point of entry. | NABH Official Portal (`nabh.co`): https://www.nabh.co |
| **CDSCO Section 26A Ban (August 2024)** | **Drugs and Cosmetics Act, 1940 (S.O. 3285(E) to S.O. 3440(E))**: Prohibition of **156 irrational Fixed Dose Combinations (FDCs)** for human use. | Wards and pharmacies must intercept legacy or OTC banned FDCs (multi-ingredient cold/fever/analgesic combinations) still brought in by patients. | Press Information Bureau (PIB) / MoHFW (August 2024 Gazette notifications dated Aug 2 / Aug 12, 2024): https://pib.gov.in |
| **DGHS / MoHFW Patient Safety & Formulary** | **National Formulary of India (NFI)**, **National List of Essential Medicines (NLEM)**, and draft **National Action Plan for Patient Safety (NAPPS)**. | Standardize salt-level prescribing, generic/synonym visibility, ADR tracking, and rational antimicrobial stewardship. | Directorate General of Health Services (`dghs.mohfw.gov.in`) & MoHFW (`mohfw.gov.in`): https://dghs.mohfw.gov.in |

---

## 3. Verified Indian Clinical Evidence (2024–2026)

NIJOUSH's design is grounded in peer-reviewed Indian inpatient and geriatric polypharmacy studies published between 2024 and 2026:

| Study & Authors | Setting & Cohort | Verified Quantitative Findings | Primary Source, Date & URL |
| :--- | :--- | :--- | :--- |
| **Domadiya K, Gajjar B, Gor A, Vaishnav B** (*Cureus*) | Prospective observational study of medication reconciliation at admission in trauma & emergency care at an Indian tertiary care teaching hospital. | - **93%** of participants exhibited medication discrepancies upon admission.<br>- **60.93%** of discrepancies (39 of 64) were **adding-type** (intentional additions).<br>- **39.07%** (25 of 64; reported as 55.55% relative subgroup context in paper) were **omission-type** (unintentional omissions).<br>- **68.75%** of discrepancy-affected patients had **2 discrepancies**; **31.25%** had **1 discrepancy**. | *Cureus* (Oct 14, 2024), `doi:10.7759/cureus.71459`, PubMed Central `PMC11560054`: https://www.ncbi.nlm.nih.gov/pmc/articles/PMC11560054/ |
| **Biswas T, Das A, Bagchi C** (*Bengal Physician Journal*) | Prospective evaluation of medication reconciliation in **430 elderly outpatients (age ≥60 years)** on polypharmacy (≥5 drugs) at a Kolkata tertiary care center. | - **36.04%** (155 of 430 encounters) had baseline medication errors requiring MedRec (**16.27%** prescribing, **12.79%** administration, **6.97%** dispensing).<br>- **6.97%** (30 cases) had baseline potential Drug–Drug Interactions (DDIs).<br>- Structured clinical pharmacologist MedRec reduced medication errors by **95.5%** and DDIs by **83.3%**. | *Bengal Physician Journal*, Vol. 13, Issue 2 (Apr–Jun 2026): https://www.researchgate.net/publication/393275720_Exploring_the_Scope_and_Benefit_of_Medication_Reconciliation_among_Elderly_Patients_on_Polypharmacy_in_Outpatient_Setting |
| **George M et al.** (*Bengal Physician Journal*) | Expert consensus on rational deprescribing practices in Indian geriatric polypharmacy. | Documents high hyperpolypharmacy burden and recommends structured interdisciplinary screening (Beers / STOPP-START criteria) to eliminate Potentially Inappropriate Medications (PIMs). | *Bengal Physician Journal* (2024), indexed via PMC/PubMed search ecosystem: `[Exact journal URL beyond ResearchGate/redirect not verified — omit direct deep link]` |
| **Indian Geriatric & Emergency MedRec Reviews** (*PMC / PubMed*) | Systematic reviews and cross-sectional studies across Indian teaching hospitals. | Identify India-specific drivers of reconciliation failure: uncoordinated **"crosspathy"** (Ayurveda/herbal co-use), multiple independent specialist visits without shared records, and high geriatric polypharmacy rates (frequently >70% in studied cohorts). | PubMed Central (`pmc.ncbi.nlm.nih.gov`, 2024–2025): https://pmc.ncbi.nlm.nih.gov |

---

## 4. Why Manual Medication Reconciliation Breaks in 50–300 Bed Indian Wards

| Bottleneck | Clinical Mechanism of Failure | Why Paper Forms & Western EHRs Miss It |
| :--- | :--- | :--- |
| **1. Extreme Brand Fragmentation** | A single Indian molecule (e.g., Telmisartan + Amlodipine) is sold under dozens of distinct brand names (`Telma-AM`, `Tazloc-AM`, `Telmikind-AM`) across hospital formulary vs. neighborhood pharmacies. | Junior residents and nurses cannot mentally map **253,973+ Indian brand SKUs** to exact salt strengths during a busy discharge round. |
| **2. Multi-Salt FDC Splitting & Merging** | Hospitals frequently stock single-salt generics (`Tazloc-40` + `Amlong-5`) while patients take 2-drug or 3-drug Fixed Dose Combinations (`Telma-AMH`) at home. | Manual string comparison fails completely when 1 brand equals 2 or 3 separate brands—causing silent **2x or 3x overdosing** at home. |
| **3. Unrecorded OTC & Family Habits** | Elderly patients rarely volunteer daily OTC painkillers (`Combiflam`), antacids, or cough syrups unless explicitly asked in their native language. | Paper intake sheets only capture prescription strips; unstopped NSAIDs collide with newly prescribed anticoagulants/antiplatelets. |
| **4. Handwritten & Low-Contrast Strips** | Torn blister packs, smudged ink, and hurried ward handwriting create ambiguous tokens (e.g., `Thyronorm 50 mcg` vs `50 mg`, `AZM 500` vs `AZL`). | Without a deterministic confidence gate, hurried manual transcription introduces wrong-dose or wrong-drug errors. |
| **5. Staffing Reality in Mid-Size Wards** | Unlike US/EU hospitals with dedicated ward clinical pharmacists per 20 beds, 50–300 bed Indian wards rely on overworked duty nurses and junior RMOs managing 25–40 discharges a shift. | NABH MedRec forms are either left blank, rushed after discharge, or filled without salt-level interaction checks. |

---

## 5. Primary Source Index

| Source Name | Publication / Verification Date | Verified URL |
| :--- | :--- | :--- |
| NABH Accreditation Standards Portal (6th Edition MOM) | Accessed Dec 15, 2026 | https://www.nabh.co |
| Domadiya et al., *Cureus* (PMC11560054) | Oct 14, 2024 | https://www.ncbi.nlm.nih.gov/pmc/articles/PMC11560054/ |
| Domadiya et al., DOI Record | Oct 14, 2024 | https://doi.org/10.7759/cureus.71459 |
| Biswas, Das, & Bagchi, *Bengal Physician Journal* (Vol. 13, Issue 2) | Apr–Jun 2026 | https://www.researchgate.net/publication/393275720_Exploring_the_Scope_and_Benefit_of_Medication_Reconciliation_among_Elderly_Patients_on_Polypharmacy_in_Outpatient_Setting |
| Press Information Bureau (PIB) — 156 FDCs Section 26A Ban | Aug 2024 | https://pib.gov.in |
| Directorate General of Health Services (DGHS) / MoHFW | Accessed Dec 15, 2026 | https://dghs.mohfw.gov.in |
| JuniorAlive Indian Medicine Dataset (253,973 Indian brands, MIT) | Accessed Dec 15, 2026 | https://github.com/junioralive/Indian-Medicine-Dataset |
