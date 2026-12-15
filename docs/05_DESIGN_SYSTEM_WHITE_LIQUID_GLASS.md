# 05. Design System: White Liquid-Glass

> **Scope**: Strictly **100% Pure White Theme ONLY** (zero dark mode) inspired by Apple VisionOS and Swiss MedTech precision. Complete visual token table, Haze 2 (`dev.chrisbanes.haze:2.2.0`) glass specifications, typography scale, 2.5D translucent glass vector rules, and clinical anti-alert-fatigue governance.

---

## 1. Non-Negotiable Theme Rule: Pure White Only (No Dark Mode)

- **Hard Enforcement**: NIJOUSH operates exclusively in a high-legibility **Porcelain White** clinical daylight theme (`#F7F9FB` / `#FFFFFF`).
- **Bright Ward Optimization**: Indian hospital wards run under harsh overhead fluorescent lighting and bedside daylight. Dark-mode translucent cards reduce contrast on tiny `mg`/`mcg` dosage numbers and tire eyes during rapid paper-to-screen comparison.
- **Android Implementation Guardrail**:
  - `NijoushTheme.kt` **MUST NOT** branch on `isSystemInDarkTheme()`.
  - `android/app/src/main/res/values-night/` **MUST NOT** exist or override light surface tokens.
  - At least **90% of viewport area** remains clean porcelain white negative space with quiet mineral typography.

---

## 2. Color & Semantic Token Table

| Token Role | Token Name (`Color.kt`) | Hex Code | Alpha / Spec | Clinical Usage Rule |
| :--- | :--- | :--- | :--- | :--- |
| **Canvas Base** | `CanvasPorcelainMist` | `#F7F9FB` | `100%` | Primary app background behind glass cards. |
| **Card Highlight** | `SurfacePureWhite` | `#FFFFFF` | `72%` (`0.72f`) on glass; `100%` on PDF | Translucent frosted glass card fill and pure white report surfaces. |
| **Specular Rim** | `GlassSpecularRim` | `#FFFFFF` | `90%` (`0.90f`), `1.dp` top edge | Crisp top specular rim simulating VisionOS glass refraction. |
| **Mineral Border** | `GlassMineralBorder` | `#DDE5ED` | `100%`, `1.dp` subtle outline | Hairline card containment without thick cartoon outlines. |
| **Primary Ink** | `InkPrimary` | `#0D141C` | `100%` | Drug names, headings, patient bed alias, clinical titles. |
| **Secondary Ink** | `InkSecondary` | `#5C6B7A` | `100%` | Salt breakdowns, timestamps, frequency captions, metadata. |
| **Primary Brand** | `DeepMineralPetrol` | `#0B3B49` | `100%` | Primary action buttons (`Sign Off`, `Confirm`), active tab indicators, high-trust headers. |
| **Secondary Brand** | `OpalescentAqua` | `#22B8B0` | `100%` | Verified `MATCHED` / `INFO` badges, NABH Ready indicator, 2.5D glass accents. |
| **Tertiary Accent** | `TitaniumBronze` | `#B86442` | `100%` | Subtle warm hardware/metallic badge accent for `BRAND_SWITCH_EQUIVALENCE` tags & audio pills. |
| **Danger Alert** | `RoseCrimsonAlert` | `#D92D4B` | `100%` badge / `10%` tint | **Strictly reserved** for `CRITICAL` clinical hazards (`ALLERGY_CONFLICT`, `DUPLICATE_THERAPY`, `SAFETY_INTERACTION`, `BANNED_FDC_ALERT`). |
| **Check / Warning** | `MineralAmberWarning` | `#C97A10` | `100%` badge / `10%` tint | **Strictly reserved** for `MODERATE` checks (`OMITTED`, `DOSE_MODIFIED`, `BRAND_SWITCH_EQUIVALENCE`, `<90%` Nurse Gate, `UNRESOLVED_BRAND`). |

### Forbidden Visual Patterns
- **NO** dark mode or inverted charcoal surfaces.
- **NO** generic saturated hospital blue (`#007BFF` / `#2196F3`).
- **NO** loud neon glows, cyberpunk gradients, or thick black cartoon icon borders.

---

## 3. Haze 2 Glass & Elevation Specification

NIJOUSH uses **Haze 2** (`dev.chrisbanes.haze:haze:2.2.0`, `haze-blur:2.2.0`, `haze-glass:2.2.0`) verified on Maven Central:

| Property | Specification | Implementation Notes (`GlassModifiers.kt`) |
| :--- | :--- | :--- |
| **Background Capture** | `Modifier.hazeSource(state = hazeState)` | Applied to the `#F7F9FB` porcelain canvas & soft ambient mineral orbs behind cards. |
| **Blur & Tint** | `hazeBlur` / `hazeGlass` with `blurRadius = 24.dp` | `containerColor = Color.White.copy(alpha = 0.72f)` with subtle light frost tint (`noiseFactor = 0.04f`). |
| **Specular Top Highlight** | `1.dp` linear vertical gradient border | Top edge `Color.White.copy(alpha = 0.90f)` fading into `#DDE5ED` along sides/bottom. |
| **Corner Geometry** | Continuous rounded corners (`20.dp` cards, `14.dp` modals, `10.dp` dosage pills) | Matches Haze 2.2.0 continuous rounded corner clipping. |
| **Diffused Shadow** | `ambientColor = Color(0xFF0B3B49).copy(alpha = 0.06f)` | Soft `8.dp–12.dp` diffused elevation (`spotColor` alpha `0.08f`)—never harsh grey drop shadows. |
| **Performance Budget** | Bounded `HazeState` on primary scrollable sheets only | Keeps frame times `< 16.6 ms` on iQOO 16 and mid-tier Android devices. |

---

## 4. Typography Scale (`Type.kt`)

Loaded via `androidx.compose.ui:ui-text-google-fonts` (`com.google.android.gms` provider):

| Role | Font Family | Weight | Size / Line Height | Letter Spacing | Usage |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Display / Hero** | `Space Grotesk` | `Bold` (700) | `28.sp / 34.sp` | `-0.5.sp` | Screen titles (`Bedside Capture`, `Reconciliation Review`). |
| **Section Header** | `Space Grotesk` | `SemiBold` (600) | `20.sp / 26.sp` | `-0.2.sp` | Bucket headers (`HOME`, `VOICE`, `DISCHARGE`), critical banner headers. |
| **Card Title** | `Space Grotesk` | `SemiBold` (600) | `16.sp / 22.sp` | `0.sp` | Brand names (`Telma-AM`, `Augmentin 625`), finding headlines. |
| **Clinical Body** | `Inter` | `Regular` / `Medium` (400/500) | `14.sp / 20.sp` | `0.1.sp` | Clinical rationale, recommended actions, nurse instructions. |
| **Caption / Meta** | `Inter` | `Regular` (400) | `12.sp / 16.sp` | `0.2.sp` | Provenance tags, patient age/eGFR context, timestamps. |
| **Dosage / Salt Tag** | `JetBrains Mono` | `Medium` / `SemiBold` (500/600) | `13.sp / 18.sp` | `0.sp` | **Mandatory** for all strengths (`50 mcg`, `40 mg`, `625 mg`), frequencies (`OD`, `BD`), eGFR (`48.0`), and OCR confidence (`86%`). Prevents `50 mcg` vs `50 mg` misreads. |

---

## 5. 2.5D Translucent Glass Vector Guidelines

All custom illustrations and status icons (empty state strips, 3-bucket capsules, Family Card morning/night cues, 2.5D pill layers) follow Swiss MedTech glass iconography rules:
- **Geometry**: Clean `1.5.dp` rounded vector strokes with translucent layered fills (`#22B8B0` at `15%–25%` alpha over `#FFFFFF` at `80%` alpha) creating subtle 2.5D depth.
- **No Clutter**: Maximum 3 geometric primitives per icon; zero drop-shadow clipart or thick black comic outlines.
- **Family Care Card Clarity**: Use unmistakable sunlit morning/afternoon/moon icons paired with large `Space Grotesk` **STOP** (Rose-Crimson `#D92D4B`) vs **START / CONTINUE** (Deep Mineral Petrol `#0B3B49` / Aqua `#22B8B0`) pills for elderly comprehension.

---

## 6. Clinical Anti-Alert-Fatigue Governance

Alert fatigue causes nurses and RMOs to click past real dangers. NIJOUSH enforces five strict UI rules:

1. **Color Scarcity**: `#D92D4B` (Rose-Crimson) and `#C97A10` (Mineral Amber) appear **ONLY** on unresolved clinical flags or `<90%` OCR gates—never on navigation chrome or branding.
2. **Severity-First Folding**:
   - **Expanded by Default**: `CRITICAL` (`#D92D4B`) and `MODERATE` (`#C97A10`) cards stay expanded at the top of `ReconciliationReviewScreen`.
   - **Collapsed by Default**: Safe `MATCHED` (`#22B8B0` Aqua) items collapse into a single summary pill (`2 Matched & Verified — Tap to Expand`) so clinicians focus 100% on actionable hazards.
3. **1-to-N Equivalence Grouping**: `Telma-AM` (`HOME`) vs `Tazloc-40` + `Amlong-5` (`DISCHARGE`) renders as **one unified `BRAND_SWITCH_EQUIVALENCE` bridge card** rather than 3 noisy duplicate/omission alerts.
4. **Single-Tap Gate Isolation**: Only items with `ocr_confidence < 0.90` open `ConfidenceCropModal`—high-confidence (`>= 0.90`) lines flow silently without interrupting the nurse.
5. **Provenance Badge Discipline**: Every clinical flag displays a single concise `JetBrains Mono` provenance chip (`SQLITE_DRUG_DB`, `TIER1_RULE`, `CDSCO_BANNED_LIST`) rather than multi-paragraph AI boilerplate.
