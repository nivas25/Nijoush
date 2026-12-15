#!/usr/bin/env python3
"""
NIJOUSH Deterministic Indian Medication Reconciliation & Provenance Engine (Python PoC).

Implements SPEC.md §3.1, §3.3, and §3.4:
  - Offline SQLite FTS5 drug resolution with FTS5 query sanitization (hyphen-safe)
  - Canonical salt & mcg->mg strength normalization
  - Exact bucket scoping (DISCHARGE ∪ VOICE active safety vs HOME vs DISCHARGE transition)
  - Mutual exclusion & precedence (BRAND_SWITCH_EQUIVALENCE -> MATCHED -> DOSE_MODIFIED -> OMITTED -> NEWLY_ADDED)
  - < 0.90 OCR confidence nurse confirmation gate
  - Tier-1 clinical safety rules (CLASS_PAIR, ALLERGY_KEYWORD, MAX_DAILY_DOSE, SAME_CLASS_DUPLICATION, CONDITION_CLASS_PAIR)
  - CDSCO Section 26A banned FDC detection
  - ProvenanceFactVerifier anti-hallucination gate
"""

from __future__ import annotations

import difflib
import json
import re
import sqlite3
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Literal

REPO_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DB_PATH = REPO_ROOT / "data" / "curated" / "demo_subset.db"
DEFAULT_RULES_PATH = REPO_ROOT / "data" / "curated" / "tier1_safety_rules.json"

SCHEMA_VERSION = "1.0.0"
STRENGTH_TOLERANCE_MG = 1e-4
OCR_CONFIDENCE_THRESHOLD = 0.90

BucketType = Literal["HOME", "VOICE", "DISCHARGE"]
SeverityType = Literal["CRITICAL", "MODERATE", "INFO"]
ResolutionMethod = Literal["EXACT", "FTS5", "FUZZY", "UNRESOLVED"]

SEVERITY_COLOR_MAP: dict[str, str] = {
    "CRITICAL": "ROSE_CRIMSON",
    "MODERATE": "MINERAL_AMBER",
    "INFO": "OPALESCENT_AQUA",
}

SALT_ALIASES: dict[str, str] = {
    "acetaminophen": "paracetamol",
    "paracetamol ip": "paracetamol",
    "clavulanate": "clavulanic acid",
    "potassium clavulanate": "clavulanic acid",
    "clavulanate potassium": "clavulanic acid",
    "clavulanic acid": "clavulanic acid",
    "acetylsalicylic acid": "aspirin",
    "acetyl salicylic acid": "aspirin",
    "thyroxine": "levothyroxine",
    "thyroxine sodium": "levothyroxine",
    "levothyroxine sodium": "levothyroxine",
    "domperidone sr": "domperidone",
    "domperidone sustained release": "domperidone",
    "amoxycillin": "amoxicillin",
    "amoxycillin trihydrate": "amoxicillin",
    "amoxicillin trihydrate": "amoxicillin",
    "metformin hydrochloride": "metformin",
    "metformin hcl": "metformin",
    "metformin sr": "metformin",
    "metformin pr": "metformin",
    "metformin er": "metformin",
    "pantoprazole sodium": "pantoprazole",
    "pantoprazole gastro resistant": "pantoprazole",
    "omeprazole magnesium": "omeprazole",
    "rabeprazole sodium": "rabeprazole",
    "amlodipine besilate": "amlodipine",
    "amlodipine besylate": "amlodipine",
    "s amlodipine": "s-amlodipine",
    "s-amlodipine": "s-amlodipine",
    "olmesartan medoxomil": "olmesartan",
    "losartan potassium": "losartan",
    "metoprolol succinate": "metoprolol",
    "metoprolol tartrate": "metoprolol",
    "atenolol": "atenolol",
    "chlorpheniramine": "chlorpheniramine maleate",
    "chlorpheniramine ip": "chlorpheniramine maleate",
    "phenylephrine hydrochloride": "phenylephrine",
    "phenylephrine hcl": "phenylephrine",
    "levocetirizine hydrochloride": "levocetirizine",
    "levocetirizine dihydrochloride": "levocetirizine",
    "cetirizine hydrochloride": "cetirizine",
    "cetirizine dihydrochloride": "cetirizine",
    "dextromethorphan hydrobromide": "dextromethorphan",
    "dextromethorphan hbr": "dextromethorphan",
    "ambroxol hydrochloride": "ambroxol",
    "ambroxol hcl": "ambroxol",
    "guaiphenesin": "guaifenesin",
    "terbutaline sulphate": "terbutaline",
    "terbutaline sulfate": "terbutaline",
    "bromhexine hydrochloride": "bromhexine",
    "bromhexine hcl": "bromhexine",
    "pioglitazone hydrochloride": "pioglitazone",
    "clopidogrel bisulfate": "clopidogrel",
    "clopidogrel bisulphate": "clopidogrel",
    "atorvastatin calcium": "atorvastatin",
    "rosuvastatin calcium": "rosuvastatin",
    "codeine phosphate": "codeine",
    "phenobarbitone": "phenobarbitone",
    "phenobarbitone sodium": "phenobarbitone",
    "phenobarbital": "phenobarbitone",
    "diclofenac sodium": "diclofenac",
    "diclofenac potassium": "diclofenac",
    "tramadol hydrochloride": "tramadol",
    "tramadol hcl": "tramadol",
    "fexofenadine hydrochloride": "fexofenadine",
    "enalapril maleate": "enalapril",
    "warfarin sodium": "warfarin",
    "ciprofloxacin hydrochloride": "ciprofloxacin",
    "levofloxacin hemihydrate": "levofloxacin",
    "diltiazem hydrochloride": "diltiazem",
    "verapamil hydrochloride": "verapamil",
    "sildenafil citrate": "sildenafil",
    "isosorbide dinitrate": "isosorbide dinitrate",
    "isosorbide mononitrate": "isosorbide mononitrate",
    "salbutamol sulphate": "salbutamol",
    "levosalbutamol sulphate": "levosalbutamol",
    "aceclofenac": "aceclofenac",
    "ibuprofen": "ibuprofen",
    "nimesulide": "nimesulide",
    "sulfamethoxazole": "sulfamethoxazole",
    "trimethoprim": "trimethoprim",
    "cotrimoxazole": "cotrimoxazole",
}


def normalize_brand(brand: str) -> str:
    return re.sub(r"[^a-z0-9]+", " ", brand.lower()).strip()


def compact_brand(brand: str) -> str:
    return re.sub(r"[^a-z0-9]+", "", brand.lower())


def sanitize_fts5_tokens(query: str) -> list[str]:
    return re.findall(r"[a-z0-9]+", query.lower())


def canonicalize_salt(name: str) -> str:
    cleaned = re.sub(r"\s+", " ", name.strip().lower())
    cleaned = re.sub(r"\s*\([^)]*\)", "", cleaned).strip()
    if cleaned in SALT_ALIASES:
        return SALT_ALIASES[cleaned]
    for suffix in (" ip", " bp", " usp", " sr", " pr", " er", " xr"):
        if cleaned.endswith(suffix):
            base = cleaned[: -len(suffix)].strip()
            if base in SALT_ALIASES:
                return SALT_ALIASES[base]
            cleaned = base
    return SALT_ALIASES.get(cleaned, cleaned)


@dataclass
class SaltComponent:
    salt_name: str
    canonical_salt: str
    atc_class: str
    strength_mg: float | None
    unit: str
    display_strength: str

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "SaltComponent":
        return cls(
            salt_name=str(data["salt_name"]),
            canonical_salt=canonicalize_salt(str(data["canonical_salt"])),
            atc_class=str(data["atc_class"]),
            strength_mg=float(data["strength_mg"]) if data.get("strength_mg") is not None else None,
            unit=str(data["unit"]),
            display_strength=str(data["display_strength"]),
        )


@dataclass
class PatientContext:
    patient_alias: str
    age_years: int
    sex: Literal["M", "F", "O"]
    allergies: list[str] = field(default_factory=list)
    conditions: list[str] = field(default_factory=list)
    egfr_ml_min: float | None = None


@dataclass
class CapturedMedItem:
    item_id: str
    bucket: BucketType
    raw_text: str
    brand_query: str
    dose_text: str | None = None
    frequency_per_day: float | None = None
    ocr_confidence: float = 1.0
    nurse_confirmed: bool = False
    crop_ref: str | None = None


@dataclass
class ReconciliationRequest:
    patient_context: PatientContext
    captured_items: list[CapturedMedItem]


@dataclass
class ProvenanceRecord:
    verified: bool
    source_type: Literal[
        "SQLITE_DRUG_DB",
        "CDSCO_BANNED_LIST",
        "TIER1_RULE",
        "DETERMINISTIC_DIFF",
        "UNVERIFIED_BLOCKED",
    ]
    source_id: str
    evidence_text: str


@dataclass
class ResolvedMedItem:
    item_id: str
    bucket: BucketType
    brand_query: str
    matched_brand: str | None
    db_drug_id: int | None
    resolution_method: ResolutionMethod
    salts: list[SaltComponent]
    requires_nurse_confirmation: bool
    ocr_confidence: float
    provenance: ProvenanceRecord


@dataclass
class DiffFinding:
    finding_id: str
    finding_type: str
    severity: SeverityType
    ui_color_token: str
    title: str
    clinical_detail: str
    involved_item_ids: list[str]
    involved_salts: list[str]
    recommended_action: str
    provenance: ProvenanceRecord


@dataclass
class ReconciliationResult:
    schema_version: str
    db_version: str
    patient_context: PatientContext
    resolved_items: list[ResolvedMedItem]
    diff_findings: list[DiffFinding]
    summary_counts: dict[str, int]
    nabh_ready: bool

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def _salt_signature(s: SaltComponent) -> tuple[str, float | None, str | None, str | None]:
    if s.strength_mg is not None:
        return (s.canonical_salt, round(s.strength_mg, 4), None, None)
    return (
        s.canonical_salt,
        None,
        s.unit.strip().lower(),
        s.display_strength.strip().lower(),
    )


def _salts_equal_strength(s1: SaltComponent, s2: SaltComponent) -> bool:
    if s1.canonical_salt != s2.canonical_salt:
        return False
    if s1.strength_mg is not None and s2.strength_mg is not None:
        return abs(s1.strength_mg - s2.strength_mg) <= STRENGTH_TOLERANCE_MG
    return (
        s1.strength_mg is None
        and s2.strength_mg is None
        and s1.unit.strip().lower() == s2.unit.strip().lower()
        and s1.display_strength.strip().lower() == s2.display_strength.strip().lower()
    )


def _canonical_salts_key(salts: list[SaltComponent]) -> str:
    return "+".join(sorted({s.canonical_salt for s in salts}))


class DrugLookupRepository:
    """Offline SQLite FTS5 drug & CDSCO banned FDC lookup repository."""

    def __init__(self, db_path: Path | str = DEFAULT_DB_PATH) -> None:
        self.db_path = Path(db_path)
        if not self.db_path.exists():
            raise FileNotFoundError(f"Drug database not found at {self.db_path}")
        self.conn = sqlite3.connect(str(self.db_path))
        self.conn.row_factory = sqlite3.Row

    def close(self) -> None:
        self.conn.close()

    def get_metadata(self) -> dict[str, str]:
        rows = self.conn.execute("SELECT key, value FROM db_metadata").fetchall()
        return {r["key"]: r["value"] for r in rows}

    def get_banned_fdc_by_salts(self, salts: list[SaltComponent]) -> dict[str, Any] | None:
        if not salts:
            return None
        key = _canonical_salts_key(salts)
        row = self.conn.execute(
            "SELECT * FROM banned_fdcs WHERE canonical_salts_key = ? LIMIT 1",
            (key,),
        ).fetchone()
        return dict(row) if row else None

    def get_drug_by_id(self, drug_id: int) -> dict[str, Any] | None:
        row = self.conn.execute("SELECT * FROM drugs WHERE id = ?", (drug_id,)).fetchone()
        return dict(row) if row else None

    def resolve_brand(self, query: str) -> tuple[dict[str, Any] | None, ResolutionMethod]:
        tokens = sanitize_fts5_tokens(query)
        if not tokens:
            return None, "UNRESOLVED"

        norm_q = " ".join(tokens)
        comp_q = "".join(tokens)

        # 1. Exact normalized brand match (or compact alphanumeric match)
        row = self.conn.execute(
            "SELECT * FROM drugs WHERE normalized_brand = ? LIMIT 1",
            (norm_q,),
        ).fetchone()
        if row:
            return dict(row), "EXACT"

        row = self.conn.execute(
            "SELECT * FROM drugs WHERE REPLACE(normalized_brand, ' ', '') = ? LIMIT 1",
            (comp_q,),
        ).fetchone()
        if row:
            return dict(row), "EXACT"

        # 2. Sanitized FTS5 MATCH query (quoted tokens so '-' never acts as NOT)
        fts_and_query = " ".join(f'"{tok}"' for tok in tokens)
        candidates = self.conn.execute(
            """
            SELECT d.*, bm25(drugs_fts) AS rank
            FROM drugs_fts
            JOIN drugs d ON d.id = drugs_fts.rowid
            WHERE drugs_fts MATCH ?
            ORDER BY rank
            LIMIT 8
            """,
            (fts_and_query,),
        ).fetchall()

        if candidates:
            best = max(
                candidates,
                key=lambda r: difflib.SequenceMatcher(None, comp_q, compact_brand(r["brand_name"])).ratio(),
            )
            sim = difflib.SequenceMatcher(None, comp_q, compact_brand(best["brand_name"])).ratio()
            if sim >= 0.72:
                return dict(best), "FTS5"

        # FTS5 OR/prefix fallback for OCR variants like "Telma AM" vs "Telma-AMH" or minor suffixes
        fts_or_query = " OR ".join(f'"{tok}"*' for tok in tokens)
        candidates_or = self.conn.execute(
            """
            SELECT d.*, bm25(drugs_fts) AS rank
            FROM drugs_fts
            JOIN drugs d ON d.id = drugs_fts.rowid
            WHERE drugs_fts MATCH ?
            ORDER BY rank
            LIMIT 12
            """,
            (fts_or_query,),
        ).fetchall()

        if candidates_or:
            best = max(
                candidates_or,
                key=lambda r: difflib.SequenceMatcher(None, comp_q, compact_brand(r["brand_name"])).ratio(),
            )
            sim = difflib.SequenceMatcher(None, comp_q, compact_brand(best["brand_name"])).ratio()
            if sim >= 0.82:
                return dict(best), "FTS5"

        # 3. High-threshold fuzzy brand scan (handles minor OCR character substitutions like 'l'->'I')
        first_prefix = tokens[0][:3] if len(tokens[0]) >= 3 else tokens[0]
        fuzzy_pool = self.conn.execute(
            "SELECT * FROM drugs WHERE normalized_brand LIKE ? LIMIT 150",
            (f"{first_prefix}%",),
        ).fetchall()
        if not fuzzy_pool:
            fuzzy_pool = self.conn.execute("SELECT * FROM drugs LIMIT 500").fetchall()

        best_row = None
        best_ratio = 0.0
        for r in fuzzy_pool:
            ratio = max(
                difflib.SequenceMatcher(None, norm_q, r["normalized_brand"]).ratio(),
                difflib.SequenceMatcher(None, comp_q, compact_brand(r["brand_name"])).ratio(),
            )
            if ratio > best_ratio:
                best_ratio = ratio
                best_row = r

        if best_row is not None and best_ratio >= 0.82:
            return dict(best_row), "FUZZY"

        return None, "UNRESOLVED"


class ProvenanceFactVerifier:
    """
    Anti-hallucination verifier (SPEC.md §3.4).
    Any optional SLM/LLM extracted drug or clinical claim MUST pass verification
    against SQLite `drugs`, `banned_fdcs`, or `tier1_safety_rules.json`.
    """

    def __init__(
        self,
        repo: DrugLookupRepository,
        rules_data: dict[str, Any],
    ) -> None:
        self.repo = repo
        self.rules_by_id: dict[str, dict[str, Any]] = {
            r["rule_id"]: r for r in rules_data.get("rules", [])
        }

    def verify_brand_salts_claim(
        self,
        brand_name: str,
        claimed_salts: list[str] | None = None,
    ) -> ProvenanceRecord:
        row, method = self.repo.resolve_brand(brand_name)
        if row is None or method == "UNRESOLVED":
            return ProvenanceRecord(
                verified=False,
                source_type="UNVERIFIED_BLOCKED",
                source_id="NONE",
                evidence_text=f"Blocked: brand '{brand_name}' is not present in SQLite drug database.",
            )

        db_salts = {
            canonicalize_salt(s["canonical_salt"])
            for s in json.loads(row["salts_json"])
        }
        if claimed_salts:
            norm_claimed = {canonicalize_salt(s) for s in claimed_salts}
            if not norm_claimed.issubset(db_salts):
                return ProvenanceRecord(
                    verified=False,
                    source_type="UNVERIFIED_BLOCKED",
                    source_id=f"drugs:{row['id']}",
                    evidence_text=(
                        f"Blocked: claimed salts {sorted(norm_claimed)} do not match "
                        f"verified DB composition {sorted(db_salts)} for {row['brand_name']}."
                    ),
                )

        return ProvenanceRecord(
            verified=True,
            source_type="SQLITE_DRUG_DB",
            source_id=f"drugs:{row['id']}",
            evidence_text=f"Verified {row['brand_name']} ({row['salts_display']}) via {row['source_provenance']}.",
        )

    def verify_banned_fdc_claim(self, salts: list[SaltComponent]) -> ProvenanceRecord:
        banned = self.repo.get_banned_fdc_by_salts(salts)
        if not banned:
            return ProvenanceRecord(
                verified=False,
                source_type="UNVERIFIED_BLOCKED",
                source_id="NONE",
                evidence_text="Blocked: salt combination not found in CDSCO Section 26A banned FDC table.",
            )
        return ProvenanceRecord(
            verified=True,
            source_type="CDSCO_BANNED_LIST",
            source_id=banned["gazette_notification"],
            evidence_text=(
                f"{banned['fdc_combination']} prohibited under {banned['gazette_notification']} "
                f"({banned['ban_date']}): {banned['reason']} [{banned['source_url']}]"
            ),
        )

    def verify_rule_claim(self, rule_id: str) -> ProvenanceRecord:
        rule = self.rules_by_id.get(rule_id)
        if not rule:
            return ProvenanceRecord(
                verified=False,
                source_type="UNVERIFIED_BLOCKED",
                source_id="NONE",
                evidence_text=f"Blocked: clinical rule '{rule_id}' not found in tier1_safety_rules.json.",
            )
        return ProvenanceRecord(
            verified=True,
            source_type="TIER1_RULE",
            source_id=rule["rule_id"],
            evidence_text=f"{rule['provenance_source']} ({rule['provenance_url']})",
        )


class MolecularDiffEngine:
    """Deterministic Indian Medication Reconciliation Engine."""

    def __init__(
        self,
        db_path: Path | str = DEFAULT_DB_PATH,
        rules_path: Path | str = DEFAULT_RULES_PATH,
    ) -> None:
        self.repo = DrugLookupRepository(db_path)
        with Path(rules_path).open("r", encoding="utf-8") as f:
            self.rules_data = json.load(f)
        self.rules: list[dict[str, Any]] = self.rules_data.get("rules", [])
        self.verifier = ProvenanceFactVerifier(self.repo, self.rules_data)

    def close(self) -> None:
        self.repo.close()

    def __enter__(self) -> "MolecularDiffEngine":
        return self

    def __exit__(self, exc_type: Any, exc: Any, tb: Any) -> None:
        self.close()

    def reconcile(self, request: ReconciliationRequest) -> ReconciliationResult:
        meta = self.repo.get_metadata()
        db_version = meta.get("db_version", "unknown")

        resolved_items: list[ResolvedMedItem] = []
        db_rows_by_item: dict[str, dict[str, Any]] = {}
        item_freq_by_id: dict[str, float] = {}

        for cap in request.captured_items:
            row, method = self.repo.resolve_brand(cap.brand_query)
            needs_conf = (cap.ocr_confidence < OCR_CONFIDENCE_THRESHOLD) and (not cap.nurse_confirmed)
            item_freq_by_id[cap.item_id] = cap.frequency_per_day if cap.frequency_per_day is not None else 1.0

            if row is not None and method != "UNRESOLVED":
                salts = [SaltComponent.from_dict(s) for s in json.loads(row["salts_json"])]
                prov = ProvenanceRecord(
                    verified=True,
                    source_type="SQLITE_DRUG_DB",
                    source_id=f"drugs:{row['id']}",
                    evidence_text=(
                        f"Resolved '{cap.brand_query}' -> {row['brand_name']} "
                        f"({row['salts_display']}) via {method} [{row['source_provenance']}]."
                    ),
                )
                db_rows_by_item[cap.item_id] = row
                resolved_items.append(
                    ResolvedMedItem(
                        item_id=cap.item_id,
                        bucket=cap.bucket,
                        brand_query=cap.brand_query,
                        matched_brand=row["brand_name"],
                        db_drug_id=int(row["id"]),
                        resolution_method=method,
                        salts=salts,
                        requires_nurse_confirmation=needs_conf,
                        ocr_confidence=cap.ocr_confidence,
                        provenance=prov,
                    )
                )
            else:
                prov = ProvenanceRecord(
                    verified=False,
                    source_type="UNVERIFIED_BLOCKED",
                    source_id="UNRESOLVED",
                    evidence_text=(
                        f"Brand '{cap.brand_query}' was not found in offline SQLite drug database; "
                        "no salts inferred."
                    ),
                )
                resolved_items.append(
                    ResolvedMedItem(
                        item_id=cap.item_id,
                        bucket=cap.bucket,
                        brand_query=cap.brand_query,
                        matched_brand=None,
                        db_drug_id=None,
                        resolution_method="UNRESOLVED",
                        salts=[],
                        requires_nurse_confirmation=needs_conf,
                        ocr_confidence=cap.ocr_confidence,
                        provenance=prov,
                    )
                )

        findings: list[DiffFinding] = []
        finding_seq = 0

        def next_id(prefix: str) -> str:
            nonlocal finding_seq
            finding_seq += 1
            return f"{prefix}_{finding_seq:03d}"

        # 1. Unresolved Brand Findings (never hallucinate salts)
        for r_item in resolved_items:
            if r_item.resolution_method == "UNRESOLVED":
                findings.append(
                    DiffFinding(
                        finding_id=next_id("UNRES"),
                        finding_type="UNRESOLVED_BRAND",
                        severity="MODERATE",
                        ui_color_token=SEVERITY_COLOR_MAP["MODERATE"],
                        title=f"Unresolved brand: {r_item.brand_query}",
                        clinical_detail=(
                            f"'{r_item.brand_query}' ({r_item.bucket}) could not be verified in the offline "
                            "SQLite FTS5 drug database. Zero salts were inferred to prevent hallucination."
                        ),
                        involved_item_ids=[r_item.item_id],
                        involved_salts=[],
                        recommended_action="Verify physical medicine strip/prescription manually or use nurse confirmation crop.",
                        provenance=r_item.provenance,
                    )
                )

        # 2. Longitudinal Transition Scope (HOME vs DISCHARGE)
        self._evaluate_home_vs_discharge(resolved_items, findings, next_id)

        # 3. Active Regimen Scope (DISCHARGE ∪ VOICE)
        active_items = [it for it in resolved_items if it.bucket in ("DISCHARGE", "VOICE") and it.salts]

        self._evaluate_duplicate_therapy(active_items, findings, next_id)
        self._evaluate_banned_fdcs(active_items, db_rows_by_item, findings, next_id)
        self._evaluate_tier1_rules(request.patient_context, active_items, item_freq_by_id, findings, next_id)

        # Deterministic sort: CRITICAL -> MODERATE -> INFO
        severity_rank = {"CRITICAL": 0, "MODERATE": 1, "INFO": 2}
        findings.sort(key=lambda f: (severity_rank.get(f.severity, 9), f.finding_id))

        summary_counts = {
            "critical": sum(1 for f in findings if f.severity == "CRITICAL"),
            "moderate": sum(1 for f in findings if f.severity == "MODERATE"),
            "info": sum(1 for f in findings if f.severity == "INFO"),
            "matched": sum(1 for f in findings if f.finding_type == "MATCHED"),
            "omitted": sum(1 for f in findings if f.finding_type == "OMITTED"),
            "newly_added": sum(1 for f in findings if f.finding_type == "NEWLY_ADDED"),
            "brand_switch_overlaps": sum(
                1 for f in findings if f.finding_type == "BRAND_SWITCH_EQUIVALENCE"
            ),
            "needs_nurse_confirmation": sum(
                1 for it in resolved_items if it.requires_nurse_confirmation
            ),
            "unresolved_brands": sum(
                1 for it in resolved_items if it.resolution_method == "UNRESOLVED"
            ),
        }

        nabh_ready = (
            summary_counts["needs_nurse_confirmation"] == 0
            and summary_counts["unresolved_brands"] == 0
        )

        return ReconciliationResult(
            schema_version=SCHEMA_VERSION,
            db_version=db_version,
            patient_context=request.patient_context,
            resolved_items=resolved_items,
            diff_findings=findings,
            summary_counts=summary_counts,
            nabh_ready=nabh_ready,
        )

    def _evaluate_home_vs_discharge(
        self,
        resolved_items: list[ResolvedMedItem],
        findings: list[DiffFinding],
        next_id: Any,
    ) -> None:
        home_items = [it for it in resolved_items if it.bucket == "HOME" and it.salts]
        disc_items = [it for it in resolved_items if it.bucket == "DISCHARGE" and it.salts]

        bridged_home_ids: set[str] = set()
        bridged_disc_ids: set[str] = set()

        # 1a. 1-to-1 Brand Switch Equivalence (e.g., Pan-D -> Pantocid-D)
        for h in home_items:
            if h.item_id in bridged_home_ids:
                continue
            h_sigs = sorted(_salt_signature(s) for s in h.salts)
            h_norm = normalize_brand(h.matched_brand or h.brand_query)
            for d in disc_items:
                if d.item_id in bridged_disc_ids:
                    continue
                d_norm = normalize_brand(d.matched_brand or d.brand_query)
                if h_norm == d_norm:
                    continue
                d_sigs = sorted(_salt_signature(s) for s in d.salts)
                if h_sigs == d_sigs:
                    bridged_home_ids.add(h.item_id)
                    bridged_disc_ids.add(d.item_id)
                    salts_list = sorted({s.canonical_salt for s in h.salts})
                    salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in h.salts)
                    findings.append(
                        DiffFinding(
                            finding_id=next_id("BSW"),
                            finding_type="BRAND_SWITCH_EQUIVALENCE",
                            severity="CRITICAL",
                            ui_color_token="MINERAL_AMBER",
                            title=f"Brand switch equivalence: {h.matched_brand} -> {d.matched_brand}",
                            clinical_detail=(
                                f"Home brand '{h.matched_brand}' and Discharge brand '{d.matched_brand}' "
                                f"contain identical active molecules ({salt_desc}). Taking both causes silent "
                                "2x therapeutic duplication."
                            ),
                            involved_item_ids=[h.item_id, d.item_id],
                            involved_salts=salts_list,
                            recommended_action=(
                                f"Counsel patient/family to STOP Home '{h.matched_brand}' when starting "
                                f"Discharge '{d.matched_brand}'."
                            ),
                            provenance=ProvenanceRecord(
                                verified=True,
                                source_type="DETERMINISTIC_DIFF",
                                source_id="RULE_BRAND_SWITCH_1TO1",
                                evidence_text=(
                                    f"Exact molecular & strength equivalence ({salt_desc}) between "
                                    f"{h.matched_brand} and {d.matched_brand}."
                                ),
                            ),
                        )
                    )
                    break

        # 1b. 1-to-N FDC-split Brand Switch Equivalence (e.g., Telma-AM -> Tazloc-40 + Amlong-5)
        for h in home_items:
            if h.item_id in bridged_home_ids or len(h.salts) < 2:
                continue
            h_norm = normalize_brand(h.matched_brand or h.brand_query)
            h_sigs = sorted(_salt_signature(s) for s in h.salts)

            # Candidate discharge items with distinct brand and subset of h's salt signatures
            cands = [
                d
                for d in disc_items
                if d.item_id not in bridged_disc_ids
                and normalize_brand(d.matched_brand or d.brand_query) != h_norm
                and all(_salt_signature(s) in h_sigs for s in d.salts)
            ]
            cover = self._find_exact_cover(h_sigs, cands)
            if cover and len(cover) >= 2:
                bridged_home_ids.add(h.item_id)
                for d in cover:
                    bridged_disc_ids.add(d.item_id)
                disc_names = " + ".join(d.matched_brand or d.brand_query for d in cover)
                salts_list = sorted({s.canonical_salt for s in h.salts})
                salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in h.salts)
                findings.append(
                    DiffFinding(
                        finding_id=next_id("BSW"),
                        finding_type="BRAND_SWITCH_EQUIVALENCE",
                        severity="CRITICAL",
                        ui_color_token="MINERAL_AMBER",
                        title=f"FDC split equivalence: {h.matched_brand} -> {disc_names}",
                        clinical_detail=(
                            f"Home FDC '{h.matched_brand}' is molecularly identical to Discharge split "
                            f"regimen '{disc_names}' ({salt_desc}). Continuing Home '{h.matched_brand}' "
                            "alongside Discharge tablets causes silent 2x therapeutic duplication."
                        ),
                        involved_item_ids=[h.item_id] + [d.item_id for d in cover],
                        involved_salts=salts_list,
                        recommended_action=(
                            f"Instruct patient/nurse to DISCONTINUE Home '{h.matched_brand}' immediately "
                            f"when administering '{disc_names}'."
                        ),
                        provenance=ProvenanceRecord(
                            verified=True,
                            source_type="DETERMINISTIC_DIFF",
                            source_id="RULE_BRAND_SWITCH_FDC_SPLIT",
                            evidence_text=(
                                f"Exact 1-to-{len(cover)} salt & strength decomposition ({salt_desc}) "
                                f"between {h.matched_brand} and {disc_names}."
                            ),
                        ),
                    )
                )

        # 1c. N-to-1 FDC-merge Brand Switch Equivalence (e.g., Tazloc-40 + Amlong-5 -> Telma-AM)
        for d in disc_items:
            if d.item_id in bridged_disc_ids or len(d.salts) < 2:
                continue
            d_norm = normalize_brand(d.matched_brand or d.brand_query)
            d_sigs = sorted(_salt_signature(s) for s in d.salts)
            cands = [
                h
                for h in home_items
                if h.item_id not in bridged_home_ids
                and normalize_brand(h.matched_brand or h.brand_query) != d_norm
                and all(_salt_signature(s) in d_sigs for s in h.salts)
            ]
            cover = self._find_exact_cover(d_sigs, cands)
            if cover and len(cover) >= 2:
                bridged_disc_ids.add(d.item_id)
                for h in cover:
                    bridged_home_ids.add(h.item_id)
                home_names = " + ".join(h.matched_brand or h.brand_query for h in cover)
                salts_list = sorted({s.canonical_salt for s in d.salts})
                salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in d.salts)
                findings.append(
                    DiffFinding(
                        finding_id=next_id("BSW"),
                        finding_type="BRAND_SWITCH_EQUIVALENCE",
                        severity="CRITICAL",
                        ui_color_token="MINERAL_AMBER",
                        title=f"FDC merge equivalence: {home_names} -> {d.matched_brand}",
                        clinical_detail=(
                            f"Home single-agent regimen '{home_names}' is consolidated into Discharge FDC "
                            f"'{d.matched_brand}' ({salt_desc}). Continuing Home tablets causes 2x duplication."
                        ),
                        involved_item_ids=[h.item_id for h in cover] + [d.item_id],
                        involved_salts=salts_list,
                        recommended_action=(
                            f"Instruct patient/nurse to DISCONTINUE Home '{home_names}' and take only "
                            f"Discharge '{d.matched_brand}'."
                        ),
                        provenance=ProvenanceRecord(
                            verified=True,
                            source_type="DETERMINISTIC_DIFF",
                            source_id="RULE_BRAND_SWITCH_FDC_MERGE",
                            evidence_text=(
                                f"Exact {len(cover)}-to-1 salt & strength merge ({salt_desc}) into {d.matched_brand}."
                            ),
                        ),
                    )
                )

        # Build unbridged salt slot lists: (ResolvedMedItem, salt_idx, SaltComponent)
        home_slots: list[tuple[ResolvedMedItem, int, SaltComponent]] = [
            (h, idx, s)
            for h in home_items
            if h.item_id not in bridged_home_ids
            for idx, s in enumerate(h.salts)
        ]
        disc_slots: list[tuple[ResolvedMedItem, int, SaltComponent]] = [
            (d, idx, s)
            for d in disc_items
            if d.item_id not in bridged_disc_ids
            for idx, s in enumerate(d.salts)
        ]

        used_home_slots: set[tuple[str, int]] = set()
        used_disc_slots: set[tuple[str, int]] = set()

        # 2a. Whole-item MATCHED for unbridged HOME & DISCHARGE items with identical salt+strength sets
        for h in home_items:
            if h.item_id in bridged_home_ids:
                continue
            h_sigs = sorted(_salt_signature(s) for s in h.salts)
            for d in disc_items:
                if d.item_id in bridged_disc_ids:
                    continue
                if any((d.item_id, i) in used_disc_slots for i in range(len(d.salts))):
                    continue
                if any((h.item_id, i) in used_home_slots for i in range(len(h.salts))):
                    continue
                d_sigs = sorted(_salt_signature(s) for s in d.salts)
                if h_sigs == d_sigs:
                    for i in range(len(h.salts)):
                        used_home_slots.add((h.item_id, i))
                    for i in range(len(d.salts)):
                        used_disc_slots.add((d.item_id, i))
                    salts_list = sorted({s.canonical_salt for s in h.salts})
                    salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in h.salts)
                    findings.append(
                        DiffFinding(
                            finding_id=next_id("MAT"),
                            finding_type="MATCHED",
                            severity="INFO",
                            ui_color_token=SEVERITY_COLOR_MAP["INFO"],
                            title=f"Matched chronic therapy: {h.matched_brand}",
                            clinical_detail=(
                                f"Home '{h.matched_brand}' is continued unchanged at Discharge as "
                                f"'{d.matched_brand}' ({salt_desc})."
                            ),
                            involved_item_ids=[h.item_id, d.item_id],
                            involved_salts=salts_list,
                            recommended_action="Continue as prescribed on discharge summary.",
                            provenance=ProvenanceRecord(
                                verified=True,
                                source_type="DETERMINISTIC_DIFF",
                                source_id="RULE_EXACT_MATCH",
                                evidence_text=f"Identical brand and salt strengths ({salt_desc}).",
                            ),
                        )
                    )
                    break

        # 2b. Remaining salt-level MATCHED
        for h, hi, hs in home_slots:
            if (h.item_id, hi) in used_home_slots:
                continue
            for d, di, ds in disc_slots:
                if (d.item_id, di) in used_disc_slots:
                    continue
                if _salts_equal_strength(hs, ds):
                    used_home_slots.add((h.item_id, hi))
                    used_disc_slots.add((d.item_id, di))
                    findings.append(
                        DiffFinding(
                            finding_id=next_id("MAT"),
                            finding_type="MATCHED",
                            severity="INFO",
                            ui_color_token=SEVERITY_COLOR_MAP["INFO"],
                            title=f"Matched molecule: {hs.salt_name} ({hs.display_strength})",
                            clinical_detail=(
                                f"{hs.salt_name} {hs.display_strength} in Home '{h.matched_brand}' "
                                f"matches Discharge '{d.matched_brand}'."
                            ),
                            involved_item_ids=[h.item_id, d.item_id],
                            involved_salts=[hs.canonical_salt],
                            recommended_action="Continue molecule at reconciled dose.",
                            provenance=ProvenanceRecord(
                                verified=True,
                                source_type="DETERMINISTIC_DIFF",
                                source_id="RULE_SALT_MATCH",
                                evidence_text=f"Matched {hs.canonical_salt} {hs.display_strength}.",
                            ),
                        )
                    )
                    break

        # 3. DOSE_MODIFIED (same canonical_salt, different strength)
        for h, hi, hs in home_slots:
            if (h.item_id, hi) in used_home_slots:
                continue
            for d, di, ds in disc_slots:
                if (d.item_id, di) in used_disc_slots:
                    continue
                if hs.canonical_salt == ds.canonical_salt:
                    used_home_slots.add((h.item_id, hi))
                    used_disc_slots.add((d.item_id, di))
                    findings.append(
                        DiffFinding(
                            finding_id=next_id("MOD"),
                            finding_type="DOSE_MODIFIED",
                            severity="MODERATE",
                            ui_color_token=SEVERITY_COLOR_MAP["MODERATE"],
                            title=f"Dose modified: {hs.salt_name} ({hs.display_strength} -> {ds.display_strength})",
                            clinical_detail=(
                                f"Home '{h.matched_brand}' ({hs.salt_name} {hs.display_strength}) changed to "
                                f"Discharge '{d.matched_brand}' ({ds.salt_name} {ds.display_strength})."
                            ),
                            involved_item_ids=[h.item_id, d.item_id],
                            involved_salts=[hs.canonical_salt],
                            recommended_action="Confirm intentional dose titration with prescribing doctor and counsel patient.",
                            provenance=ProvenanceRecord(
                                verified=True,
                                source_type="DETERMINISTIC_DIFF",
                                source_id="RULE_DOSE_MODIFIED",
                                evidence_text=(
                                    f"{hs.canonical_salt} strength changed from "
                                    f"{hs.display_strength} to {ds.display_strength}."
                                ),
                            ),
                        )
                    )
                    break

        # 4. OMITTED (remaining HOME salts absent from DISCHARGE; VOICE never triggers OMITTED)
        omitted_by_item: dict[str, tuple[ResolvedMedItem, list[SaltComponent]]] = {}
        for h, hi, hs in home_slots:
            if (h.item_id, hi) in used_home_slots:
                continue
            if h.item_id not in omitted_by_item:
                omitted_by_item[h.item_id] = (h, [])
            omitted_by_item[h.item_id][1].append(hs)

        for item_id, (h, salts) in omitted_by_item.items():
            salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in salts)
            findings.append(
                DiffFinding(
                    finding_id=next_id("OMIT"),
                    finding_type="OMITTED",
                    severity="MODERATE",
                    ui_color_token=SEVERITY_COLOR_MAP["MODERATE"],
                    title=f"Chronic home medication omitted: {h.matched_brand}",
                    clinical_detail=(
                        f"Home chronic medication '{h.matched_brand}' ({salt_desc}) is missing from "
                        "the Discharge medication list."
                    ),
                    involved_item_ids=[h.item_id],
                    involved_salts=sorted({s.canonical_salt for s in salts}),
                    recommended_action=(
                        f"Verify with resident doctor whether '{h.matched_brand}' was intentionally "
                        "held or unintentionally omitted at discharge."
                    ),
                    provenance=ProvenanceRecord(
                        verified=True,
                        source_type="DETERMINISTIC_DIFF",
                        source_id="RULE_OMITTED_HOME_MED",
                        evidence_text=f"HOME salt(s) [{salt_desc}] absent from DISCHARGE bucket.",
                    ),
                )
            )

        # 5. NEWLY_ADDED (remaining DISCHARGE salts absent from HOME and not bridged)
        added_by_item: dict[str, tuple[ResolvedMedItem, list[SaltComponent]]] = {}
        for d, di, ds in disc_slots:
            if (d.item_id, di) in used_disc_slots:
                continue
            if d.item_id not in added_by_item:
                added_by_item[d.item_id] = (d, [])
            added_by_item[d.item_id][1].append(ds)

        for item_id, (d, salts) in added_by_item.items():
            salt_desc = ", ".join(f"{s.salt_name} {s.display_strength}" for s in salts)
            findings.append(
                DiffFinding(
                    finding_id=next_id("NEW"),
                    finding_type="NEWLY_ADDED",
                    severity="INFO",
                    ui_color_token=SEVERITY_COLOR_MAP["INFO"],
                    title=f"Newly added at discharge: {d.matched_brand}",
                    clinical_detail=(
                        f"Discharge medication '{d.matched_brand}' ({salt_desc}) is newly initiated "
                        "(not present in Home chronic regimen)."
                    ),
                    involved_item_ids=[d.item_id],
                    involved_salts=sorted({s.canonical_salt for s in salts}),
                    recommended_action="Confirm indication, duration, and check safety/allergy flags below.",
                    provenance=ProvenanceRecord(
                        verified=True,
                        source_type="DETERMINISTIC_DIFF",
                        source_id="RULE_NEWLY_ADDED",
                        evidence_text=f"DISCHARGE salt(s) [{salt_desc}] absent from HOME bucket.",
                    ),
                )
            )

    def _find_exact_cover(
        self,
        target_sigs: list[tuple[str, float | None, str | None, str | None]],
        candidates: list[ResolvedMedItem],
    ) -> list[ResolvedMedItem] | None:
        target_remaining = list(target_sigs)

        def backtrack(
            idx: int,
            rem: list[tuple[str, float | None, str | None, str | None]],
            chosen: list[ResolvedMedItem],
        ) -> list[ResolvedMedItem] | None:
            if not rem:
                return chosen
            if idx >= len(candidates):
                return None

            cand = candidates[idx]
            cand_sigs = [_salt_signature(s) for s in cand.salts]

            # Check if cand_sigs is a multiset subset of rem
            rem_copy = list(rem)
            fits = True
            for cs in cand_sigs:
                if cs in rem_copy:
                    rem_copy.remove(cs)
                else:
                    fits = False
                    break

            if fits:
                res = backtrack(idx + 1, rem_copy, chosen + [cand])
                if res is not None:
                    return res

            return backtrack(idx + 1, rem, chosen)

        return backtrack(0, target_remaining, [])

    def _evaluate_duplicate_therapy(
        self,
        active_items: list[ResolvedMedItem],
        findings: list[DiffFinding],
        next_id: Any,
    ) -> None:
        salt_occurrences: dict[str, list[ResolvedMedItem]] = {}
        for it in active_items:
            seen_in_item: set[str] = set()
            for s in it.salts:
                if s.canonical_salt not in seen_in_item:
                    seen_in_item.add(s.canonical_salt)
                    salt_occurrences.setdefault(s.canonical_salt, []).append(it)

        for salt_key, items in sorted(salt_occurrences.items()):
            if len(items) >= 2:
                brands = ", ".join(f"{it.matched_brand} ({it.bucket})" for it in items)
                findings.append(
                    DiffFinding(
                        finding_id=next_id("DUP"),
                        finding_type="DUPLICATE_THERAPY",
                        severity="CRITICAL",
                        ui_color_token=SEVERITY_COLOR_MAP["CRITICAL"],
                        title=f"Duplicate active ingredient: {salt_key.title()}",
                        clinical_detail=(
                            f"Active molecule '{salt_key}' appears {len(items)} times across active "
                            f"regimen ({brands}), risking additive toxicity or overdose."
                        ),
                        involved_item_ids=[it.item_id for it in items],
                        involved_salts=[salt_key],
                        recommended_action="Eliminate duplicate brand/FDC containing the same active salt.",
                        provenance=ProvenanceRecord(
                            verified=True,
                            source_type="DETERMINISTIC_DIFF",
                            source_id="RULE_INTRA_REGIMEN_DUPLICATE",
                            evidence_text=f"{salt_key} detected in {len(items)} active items: {brands}.",
                        ),
                    )
                )

    def _evaluate_banned_fdcs(
        self,
        active_items: list[ResolvedMedItem],
        db_rows_by_item: dict[str, dict[str, Any]],
        findings: list[DiffFinding],
        next_id: Any,
    ) -> None:
        for it in active_items:
            banned_row = self.repo.get_banned_fdc_by_salts(it.salts)
            db_row = db_rows_by_item.get(it.item_id, {})
            if banned_row is not None or db_row.get("is_banned_fdc") == 1:
                notif = (
                    banned_row["gazette_notification"]
                    if banned_row
                    else (db_row.get("ban_notification_ref") or "CDSCO Section 26A")
                )
                reason = (
                    banned_row["reason"]
                    if banned_row
                    else "Prohibited irrational FDC under Section 26A of Drugs and Cosmetics Act 1940"
                )
                source_url = banned_row["source_url"] if banned_row else "https://cdsco.gov.in"
                findings.append(
                    DiffFinding(
                        finding_id=next_id("BAN"),
                        finding_type="BANNED_FDC_ALERT",
                        severity="CRITICAL",
                        ui_color_token=SEVERITY_COLOR_MAP["CRITICAL"],
                        title=f"CDSCO Section 26A Prohibited FDC: {it.matched_brand}",
                        clinical_detail=(
                            f"'{it.matched_brand}' ({it.bucket}) matches CDSCO prohibited FDC notification "
                            f"{notif}: {reason}."
                        ),
                        involved_item_ids=[it.item_id],
                        involved_salts=sorted({s.canonical_salt for s in it.salts}),
                        recommended_action="Discontinue prohibited FDC immediately and replace with rational single-agent or approved therapy.",
                        provenance=ProvenanceRecord(
                            verified=True,
                            source_type="CDSCO_BANNED_LIST",
                            source_id=notif,
                            evidence_text=f"CDSCO Gazette {notif}: {reason} ({source_url})",
                        ),
                    )
                )

    def _matches_triggers(self, salt: SaltComponent, triggers: list[str]) -> bool:
        trig_lower = {t.strip().lower() for t in triggers}
        return (
            salt.canonical_salt.lower() in trig_lower
            or salt.atc_class.lower() in trig_lower
        )

    @staticmethod
    def _keyword_matches_entry(keyword: str, entry: str) -> bool:
        kw = keyword.strip().lower()
        ent = entry.strip().lower()
        if not kw or not ent:
            return False
        if kw == ent:
            return True
        kw_tokens = re.findall(r"[a-z0-9]+", kw)
        ent_tokens = re.findall(r"[a-z0-9]+", ent)
        if not kw_tokens or not ent_tokens:
            return False
        if all(t in ent_tokens for t in kw_tokens) or all(t in kw_tokens for t in ent_tokens):
            return True
        return bool(re.search(rf"(?<![a-z0-9]){re.escape(kw)}(?![a-z0-9])", ent))

    def _evaluate_tier1_rules(
        self,
        patient: PatientContext,
        active_items: list[ResolvedMedItem],
        item_freq_by_id: dict[str, float],
        findings: list[DiffFinding],
        next_id: Any,
    ) -> None:
        allergies_lower = [a.strip().lower() for a in patient.allergies if a and a.strip()]
        conditions_lower = [c.strip().lower() for c in patient.conditions if c and c.strip()]

        for rule in self.rules:
            match_type = rule["match_type"]
            prov = ProvenanceRecord(
                verified=True,
                source_type="TIER1_RULE",
                source_id=rule["rule_id"],
                evidence_text=f"{rule['provenance_source']} ({rule['provenance_url']})",
            )
            severity: SeverityType = rule["severity"]
            color_token = SEVERITY_COLOR_MAP.get(severity, "ROSE_CRIMSON")

            if match_type == "CLASS_PAIR":
                items_a: list[tuple[ResolvedMedItem, SaltComponent]] = []
                items_b: list[tuple[ResolvedMedItem, SaltComponent]] = []
                for it in active_items:
                    for s in it.salts:
                        if self._matches_triggers(s, rule["trigger_a"]):
                            items_a.append((it, s))
                        if self._matches_triggers(s, rule["trigger_b"]):
                            items_b.append((it, s))
                if items_a and items_b:
                    # Avoid trivial self-same-salt pairing
                    valid_pairs = [
                        (ia, sa, ib, sb)
                        for ia, sa in items_a
                        for ib, sb in items_b
                        if not (ia.item_id == ib.item_id and sa.canonical_salt == sb.canonical_salt)
                    ]
                    if valid_pairs:
                        involved_ids = list(
                            dict.fromkeys(
                                [ia.item_id for ia, _, _, _ in valid_pairs]
                                + [ib.item_id for _, _, ib, _ in valid_pairs]
                            )
                        )
                        involved_salts = sorted(
                            {sa.canonical_salt for _, sa, _, _ in valid_pairs}
                            | {sb.canonical_salt for _, _, _, sb in valid_pairs}
                        )
                        brands_str = " + ".join(
                            dict.fromkeys(
                                [ia.matched_brand or ia.brand_query for ia, _, _, _ in valid_pairs]
                                + [ib.matched_brand or ib.brand_query for _, _, ib, _ in valid_pairs]
                            )
                        )
                        findings.append(
                            DiffFinding(
                                finding_id=next_id("INT"),
                                finding_type=rule["category"],
                                severity=severity,
                                ui_color_token=color_token,
                                title=f"Clinical interaction ({brands_str})",
                                clinical_detail=rule["clinical_rationale"],
                                involved_item_ids=involved_ids,
                                involved_salts=involved_salts,
                                recommended_action=rule["recommended_action"],
                                provenance=prov,
                            )
                        )

            elif match_type == "ALLERGY_KEYWORD":
                kw = (rule.get("allergy_keyword") or "").strip().lower()
                if kw and any(self._keyword_matches_entry(kw, al) for al in allergies_lower):
                    hits = [
                        (it, s)
                        for it in active_items
                        for s in it.salts
                        if self._matches_triggers(s, rule["trigger_a"])
                    ]
                    if hits:
                        involved_ids = list(dict.fromkeys(it.item_id for it, _ in hits))
                        involved_salts = sorted({s.canonical_salt for _, s in hits})
                        brands_str = ", ".join(dict.fromkeys(it.matched_brand or it.brand_query for it, _ in hits))
                        findings.append(
                            DiffFinding(
                                finding_id=next_id("ALG"),
                                finding_type="ALLERGY_CONFLICT",
                                severity=severity,
                                ui_color_token=color_token,
                                title=f"Allergy conflict: {brands_str} vs '{kw}' allergy",
                                clinical_detail=rule["clinical_rationale"],
                                involved_item_ids=involved_ids,
                                involved_salts=involved_salts,
                                recommended_action=rule["recommended_action"],
                                provenance=prov,
                            )
                        )

            elif match_type == "MAX_DAILY_DOSE":
                max_mg = rule.get("max_daily_mg")
                if max_mg is None:
                    continue
                total_mg = 0.0
                hits: list[tuple[ResolvedMedItem, SaltComponent]] = []
                for it in active_items:
                    freq = item_freq_by_id.get(it.item_id, 1.0)
                    for s in it.salts:
                        if self._matches_triggers(s, rule["trigger_a"]) and s.strength_mg is not None:
                            total_mg += s.strength_mg * freq
                            hits.append((it, s))
                if hits and total_mg > float(max_mg):
                    involved_ids = list(dict.fromkeys(it.item_id for it, _ in hits))
                    involved_salts = sorted({s.canonical_salt for _, s in hits})
                    findings.append(
                        DiffFinding(
                            finding_id=next_id("MAX"),
                            finding_type=rule["category"],
                            severity=severity,
                            ui_color_token=color_token,
                            title=f"Max daily dose exceeded: {', '.join(involved_salts)} ({total_mg:.0f} mg/day > {float(max_mg):.0f} mg/day)",
                            clinical_detail=f"Computed cumulative daily exposure is {total_mg:.1f} mg/day. {rule['clinical_rationale']}",
                            involved_item_ids=involved_ids,
                            involved_salts=involved_salts,
                            recommended_action=rule["recommended_action"],
                            provenance=prov,
                        )
                    )

            elif match_type == "SAME_CLASS_DUPLICATION":
                for atc_target in rule["trigger_a"]:
                    occurrences = [
                        (it, s)
                        for it in active_items
                        for s in it.salts
                        if s.atc_class.lower() == atc_target.strip().lower()
                    ]
                    distinct_salts = sorted({s.canonical_salt for _, s in occurrences})
                    if len(distinct_salts) >= 2:
                        involved_ids = list(dict.fromkeys(it.item_id for it, _ in occurrences))
                        brands_str = " + ".join(
                            dict.fromkeys(it.matched_brand or it.brand_query for it, _ in occurrences)
                        )
                        findings.append(
                            DiffFinding(
                                finding_id=next_id("SCD"),
                                finding_type="SAME_CLASS_DUPLICATION",
                                severity=severity,
                                ui_color_token=color_token,
                                title=f"Same-class duplication ({atc_target}): {brands_str}",
                                clinical_detail=rule["clinical_rationale"],
                                involved_item_ids=involved_ids,
                                involved_salts=distinct_salts,
                                recommended_action=rule["recommended_action"],
                                provenance=prov,
                            )
                        )

            elif match_type == "CONDITION_CLASS_PAIR":
                cond_kw = (rule.get("patient_condition") or "").strip().lower()
                egfr_thresh = rule.get("egfr_threshold")
                cond_hit = bool(cond_kw and any(self._keyword_matches_entry(cond_kw, c) for c in conditions_lower))
                egfr_hit = bool(
                    egfr_thresh is not None
                    and patient.egfr_ml_min is not None
                    and patient.egfr_ml_min < float(egfr_thresh)
                )
                if cond_hit or egfr_hit:
                    hits = [
                        (it, s)
                        for it in active_items
                        for s in it.salts
                        if self._matches_triggers(s, rule["trigger_a"])
                    ]
                    if hits:
                        involved_ids = list(dict.fromkeys(it.item_id for it, _ in hits))
                        involved_salts = sorted({s.canonical_salt for _, s in hits})
                        brands_str = ", ".join(
                            dict.fromkeys(it.matched_brand or it.brand_query for it, _ in hits)
                        )
                        findings.append(
                            DiffFinding(
                                finding_id=next_id("COND"),
                                finding_type=rule["category"],
                                severity=severity,
                                ui_color_token=color_token,
                                title=f"Condition/renal risk: {brands_str} with {cond_kw or 'low eGFR'}",
                                clinical_detail=rule["clinical_rationale"],
                                involved_item_ids=involved_ids,
                                involved_salts=involved_salts,
                                recommended_action=rule["recommended_action"],
                                provenance=prov,
                            )
                        )


def build_ramesh_uncle_request() -> ReconciliationRequest:
    """Mandatory Ramesh Uncle Golden Fixture (SPEC.md §3.3)."""
    return ReconciliationRequest(
        patient_context=PatientContext(
            patient_alias="Bed-14 / Male 68y",
            age_years=68,
            sex="M",
            allergies=["penicillin"],
            conditions=["hypertension", "type_2_diabetes", "hypothyroidism", "ckd_stage_3"],
            egfr_ml_min=48.0,
        ),
        captured_items=[
            # HOME
            CapturedMedItem("H1", "HOME", "Tab Telma-AM OD", "Telma-AM", "1 tab", 1.0, 0.96, False),
            CapturedMedItem("H2", "HOME", "Tab Glycomet-GP2 OD", "Glycomet-GP2", "1 tab", 1.0, 0.95, False),
            CapturedMedItem("H3", "HOME", "Tab Thyronorm 50 OD", "Thyronorm 50", "1 tab", 1.0, 0.94, False),
            CapturedMedItem("H4", "HOME", "Tab Ecosprin 75 OD", "Ecosprin 75", "1 tab", 1.0, 0.97, False),
            CapturedMedItem("H5", "HOME", "Cap Pan-D OD", "Pan-D", "1 cap", 1.0, 0.95, False),
            # VOICE
            CapturedMedItem("V1", "VOICE", "Combiflam BD for knee pain", "Combiflam", "1 tab", 2.0, 0.95, False),
            # DISCHARGE
            CapturedMedItem("D1", "DISCHARGE", "Tab Augmentin 625 BD", "Augmentin 625", "1 tab", 2.0, 0.93, False),
            CapturedMedItem("D2", "DISCHARGE", "Tab Tazloc-40 OD", "Tazloc-40", "1 tab", 1.0, 0.94, False),
            CapturedMedItem("D3", "DISCHARGE", "Tab Amlong-5 OD", "Amlong-5", "1 tab", 1.0, 0.95, False),
            CapturedMedItem("D4", "DISCHARGE", "Tab Glycomet-GP2 OD", "Glycomet-GP2", "1 tab", 1.0, 0.96, False),
            CapturedMedItem("D5", "DISCHARGE", "Tab Ecosprin 75 OD", "Ecosprin 75", "1 tab", 1.0, 0.97, False),
            CapturedMedItem("D6", "DISCHARGE", "Cap Pantocid-D OD", "Pantocid-D", "1 cap", 1.0, 0.94, False),
        ],
    )


if __name__ == "__main__":
    with MolecularDiffEngine() as engine:
        result = engine.reconcile(build_ramesh_uncle_request())
        out_path = Path(__file__).resolve().parent / "sample_verified_output.json"
        out_path.write_text(json.dumps(result.to_dict(), indent=2), encoding="utf-8")
        print(f"[NIJOUSH] Generated {out_path}")
        print(f"Summary counts: {result.summary_counts} | nabh_ready={result.nabh_ready}")
