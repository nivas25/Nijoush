#!/usr/bin/env python3
"""
NIJOUSH Offline Indian Drug SQLite FTS5 Database Builder.

Supports:
  --build-demo : Deterministic offline build of data/curated/demo_subset.db (< 5 MB)
                 from curated CSVs + core Indian hospital/ward brand catalog.
  --build-full : Downloads MIT-licensed Indian-Medicine-Dataset (~253,973 brands) into
                 data/raw/ and builds data/nijoush_india_drugs.db merged with curated patches.
"""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import json
import re
import sqlite3
import sys
import urllib.request
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
CURATED_DIR = REPO_ROOT / "data" / "curated"
RAW_DIR = REPO_ROOT / "data" / "raw"

TRIPLE_FDCS_CSV = CURATED_DIR / "triple_fdcs_patch.csv"
BANNED_FDCS_CSV = CURATED_DIR / "cdsco_banned_fdcs_curated.csv"
DEFAULT_DEMO_DB = CURATED_DIR / "demo_subset.db"
DEFAULT_FULL_DB = REPO_ROOT / "data" / "nijoush_india_drugs.db"
FULL_DATASET_URL = (
    "https://raw.githubusercontent.com/junioralive/"
    "Indian-Medicine-Dataset/main/DATA/indian_medicine_data.csv"
)
RAW_DATASET_CSV = RAW_DIR / "indian_medicine_data.csv"

SCHEMA_VERSION = "1.0.0"

# Canonical INN alias table matching SPEC.md §3.1 and poc/nijoush_diff_engine.py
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

ATC_CLASS_MAP: dict[str, str] = {
    "telmisartan": "ARB",
    "olmesartan": "ARB",
    "losartan": "ARB",
    "valsartan": "ARB",
    "irbesartan": "ARB",
    "azilsartan": "ARB",
    "ramipril": "ACEI",
    "enalapril": "ACEI",
    "lisinopril": "ACEI",
    "perindopril": "ACEI",
    "amlodipine": "CCB",
    "s-amlodipine": "CCB",
    "cilnidipine": "CCB",
    "nifedipine": "CCB",
    "diltiazem": "NON_DHP_CCB",
    "verapamil": "NON_DHP_CCB",
    "metoprolol": "BETA_BLOCKER",
    "atenolol": "BETA_BLOCKER",
    "nebivolol": "BETA_BLOCKER",
    "bisoprolol": "BETA_BLOCKER",
    "propranolol": "BETA_BLOCKER",
    "carvedilol": "BETA_BLOCKER",
    "hydrochlorothiazide": "THIAZIDE_DIURETIC",
    "chlorthalidone": "THIAZIDE_DIURETIC",
    "indapamide": "THIAZIDE_DIURETIC",
    "furosemide": "LOOP_DIURETIC",
    "torasemide": "LOOP_DIURETIC",
    "spironolactone": "K_SPARING_DIURETIC",
    "eplerenone": "K_SPARING_DIURETIC",
    "atorvastatin": "STATIN",
    "rosuvastatin": "STATIN",
    "simvastatin": "STATIN",
    "aspirin": "ANTIPLATELET",
    "clopidogrel": "ANTIPLATELET",
    "ticagrelor": "ANTIPLATELET",
    "prasugrel": "ANTIPLATELET",
    "warfarin": "ANTICOAGULANT",
    "acenocoumarol": "ANTICOAGULANT",
    "rivaroxaban": "ANTICOAGULANT",
    "apixaban": "ANTICOAGULANT",
    "dabigatran": "ANTICOAGULANT",
    "ibuprofen": "NSAID",
    "diclofenac": "NSAID",
    "aceclofenac": "NSAID",
    "nimesulide": "NSAID",
    "naproxen": "NSAID",
    "mefenamic acid": "NSAID",
    "ketorolac": "NSAID",
    "etoricoxib": "NSAID",
    "paracetamol": "ANALGESIC_ANTIPYRETIC",
    "tramadol": "OPIOID",
    "codeine": "OPIOID",
    "pholcodine": "OPIOID",
    "amoxicillin": "PENICILLIN",
    "ampicillin": "PENICILLIN",
    "piperacillin": "PENICILLIN",
    "cloxacillin": "PENICILLIN",
    "clavulanic acid": "BETA_LACTAMASE_INHIBITOR",
    "azithromycin": "MACROLIDE",
    "clarithromycin": "MACROLIDE",
    "erythromycin": "MACROLIDE",
    "ciprofloxacin": "FLUOROQUINOLONE",
    "levofloxacin": "FLUOROQUINOLONE",
    "ofloxacin": "FLUOROQUINOLONE",
    "moxifloxacin": "FLUOROQUINOLONE",
    "sulfamethoxazole": "SULFONAMIDE",
    "cotrimoxazole": "SULFONAMIDE",
    "trimethoprim": "ANTIBIOTIC_DHFR",
    "pantoprazole": "PPI",
    "omeprazole": "PPI",
    "rabeprazole": "PPI",
    "esomeprazole": "PPI",
    "lansoprazole": "PPI",
    "domperidone": "PROKINETIC",
    "ondansetron": "ANTIEMETIC",
    "glimepiride": "SULFONYLUREA",
    "gliclazide": "SULFONYLUREA",
    "glipizide": "SULFONYLUREA",
    "glibenclamide": "SULFONYLUREA",
    "metformin": "BIGUANIDE",
    "pioglitazone": "TZD",
    "voglibose": "ALPHA_GLUCOSIDASE_INHIBITOR",
    "acarbose": "ALPHA_GLUCOSIDASE_INHIBITOR",
    "sitagliptin": "DPP4_INHIBITOR",
    "vildagliptin": "DPP4_INHIBITOR",
    "teneligliptin": "DPP4_INHIBITOR",
    "dapagliflozin": "SGLT2_INHIBITOR",
    "empagliflozin": "SGLT2_INHIBITOR",
    "levothyroxine": "THYROID_HORMONE",
    "chlorpheniramine maleate": "ANTIHISTAMINE",
    "levocetirizine": "ANTIHISTAMINE",
    "cetirizine": "ANTIHISTAMINE",
    "fexofenadine": "ANTIHISTAMINE",
    "loratadine": "ANTIHISTAMINE",
    "promethazine": "ANTIHISTAMINE",
    "phenylephrine": "DECONGESTANT",
    "dextromethorphan": "ANTITUSSIVE",
    "ambroxol": "MUCOLYTIC",
    "bromhexine": "MUCOLYTIC",
    "guaifenesin": "EXPECTORANT",
    "ammonium chloride": "EXPECTORANT",
    "salbutamol": "BRONCHODILATOR",
    "levosalbutamol": "BRONCHODILATOR",
    "terbutaline": "BRONCHODILATOR",
    "etofylline": "BRONCHODILATOR",
    "montelukast": "LEUKOTRIENE_ANTAGONIST",
    "methotrexate": "DMARD",
    "isosorbide dinitrate": "NITRATE",
    "isosorbide mononitrate": "NITRATE",
    "nitroglycerin": "NITRATE",
    "sildenafil": "PDE5_INHIBITOR",
    "tadalafil": "PDE5_INHIBITOR",
    "phenytoin": "ANTIEPILEPTIC",
    "phenobarbitone": "ANTIEPILEPTIC",
    "caffeine": "CNS_STIMULANT",
}


def normalize_brand(brand: str) -> str:
    """Lowercase, collapse punctuation/hyphens to single spaces, trim."""
    return re.sub(r"[^a-z0-9]+", " ", brand.lower()).strip()


def canonicalize_salt_name(raw_name: str) -> str:
    """Normalize raw salt name to canonical lowercase INN."""
    cleaned = re.sub(r"\s+", " ", raw_name.strip().lower())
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


def infer_atc_class(canonical_salt: str) -> str:
    if canonical_salt in ATC_CLASS_MAP:
        return ATC_CLASS_MAP[canonical_salt]
    return "OTHER"


def make_salt_component(
    salt_name: str,
    strength_value: float | None,
    unit: str,
    atc_class: str | None = None,
    display_strength: str | None = None,
) -> dict[str, Any]:
    canonical = canonicalize_salt_name(salt_name)
    resolved_atc = atc_class or infer_atc_class(canonical)
    norm_unit = unit.strip()
    unit_lower = norm_unit.lower()

    if strength_value is None:
        strength_mg = None
    elif unit_lower == "mg":
        strength_mg = round(float(strength_value), 6)
        norm_unit = "mg"
    elif unit_lower == "mcg":
        strength_mg = round(float(strength_value) / 1000.0, 6)
        norm_unit = "mcg"
    elif unit_lower == "g":
        strength_mg = round(float(strength_value) * 1000.0, 6)
        norm_unit = "g"
    elif unit_lower in ("iu", "ml", "%"):
        strength_mg = None
        norm_unit = "IU" if unit_lower == "iu" else unit_lower
    else:
        strength_mg = None

    if display_strength is None:
        if strength_value is None:
            display_strength = norm_unit
        else:
            val_str = (
                str(int(strength_value))
                if float(strength_value).is_integer()
                else f"{strength_value:g}"
            )
            display_strength = f"{val_str}{norm_unit}" if norm_unit == "%" else f"{val_str} {norm_unit}"

    return {
        "salt_name": salt_name.strip(),
        "canonical_salt": canonical,
        "atc_class": resolved_atc,
        "strength_mg": strength_mg,
        "unit": norm_unit,
        "display_strength": display_strength,
    }


COMP_PATTERN = re.compile(
    r"^\s*(?P<name>.+?)\s*\(\s*(?P<val>\d+(?:\.\d+)?)\s*(?P<unit>mg|mcg|g|iu|ml|%)(?=$|\s|\)|/).*?\)\s*$",
    re.IGNORECASE,
)


def parse_short_composition(comp_text: str) -> dict[str, Any] | None:
    """Parse Indian-Medicine-Dataset composition string like 'Amoxycillin (500mg)'."""
    text = (comp_text or "").strip()
    if not text:
        return None
    m = COMP_PATTERN.match(text)
    if m:
        name = m.group("name").strip()
        val = float(m.group("val"))
        unit = m.group("unit")
        return make_salt_component(name, val, unit)
    # Fallback without parentheses
    cleaned = re.sub(r"\s+", " ", text).strip()
    if not cleaned:
        return None
    return make_salt_component(cleaned, None, "mg", display_strength="unspecified")


def normalize_dosage_form(pack_label: str, brand_name: str = "") -> str:
    combined = f"{pack_label} {brand_name}".lower()
    if "tablet" in combined:
        return "tablet"
    if "capsule" in combined:
        return "capsule"
    if "syrup" in combined or "suspension" in combined or "solution" in combined or "bottle" in combined:
        return "syrup"
    if "injection" in combined or "vial" in combined or "ampoule" in combined:
        return "injection"
    if "drop" in combined:
        return "drops"
    if "cream" in combined or "ointment" in combined or "gel" in combined:
        return "cream"
    if "strip" in combined:
        return "strip"
    return "other"


def format_salts_display(salts: list[dict[str, Any]]) -> str:
    parts = []
    for s in salts:
        disp = s.get("display_strength", "")
        if disp and disp != "unspecified":
            parts.append(f"{s['salt_name']} ({disp})")
        else:
            parts.append(s["salt_name"])
    return " + ".join(parts)


def canonical_salts_key(salts: list[dict[str, Any]]) -> str:
    keys = sorted({s["canonical_salt"] for s in salts if s.get("canonical_salt")})
    return "+".join(keys)


def create_schema(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        DROP TABLE IF EXISTS drugs_fts;
        DROP TABLE IF EXISTS drugs;
        DROP TABLE IF EXISTS banned_fdcs;
        DROP TABLE IF EXISTS db_metadata;

        CREATE TABLE IF NOT EXISTS db_metadata (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS drugs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            brand_name TEXT NOT NULL,
            normalized_brand TEXT NOT NULL,
            manufacturer TEXT,
            price_inr REAL,
            is_discontinued INTEGER NOT NULL DEFAULT 0,
            dosage_form TEXT,
            pack_size_label TEXT,
            salts_json TEXT NOT NULL,
            salts_display TEXT NOT NULL,
            salt_count INTEGER NOT NULL,
            is_banned_fdc INTEGER NOT NULL DEFAULT 0,
            ban_notification_ref TEXT,
            source_provenance TEXT NOT NULL
        );

        CREATE INDEX IF NOT EXISTS idx_drugs_norm_brand ON drugs(normalized_brand);

        CREATE VIRTUAL TABLE IF NOT EXISTS drugs_fts USING fts5(
            brand_name,
            normalized_brand,
            salts_display,
            manufacturer,
            content='drugs',
            content_rowid='id',
            tokenize='unicode61 remove_diacritics 2'
        );

        CREATE TABLE IF NOT EXISTS banned_fdcs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            fdc_combination TEXT NOT NULL,
            canonical_salts_key TEXT NOT NULL,
            gazette_notification TEXT NOT NULL,
            ban_date TEXT NOT NULL,
            reason TEXT NOT NULL,
            source_url TEXT NOT NULL
        );

        CREATE INDEX IF NOT EXISTS idx_banned_salts_key ON banned_fdcs(canonical_salts_key);
        """
    )


def load_banned_fdcs(conn: sqlite3.Connection) -> dict[str, str]:
    """Load cdsco_banned_fdcs_curated.csv into banned_fdcs table and return salt_key -> gazette map."""
    banned_map: dict[str, str] = {}
    with BANNED_FDCS_CSV.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        rows_to_insert = []
        for row in reader:
            key = "+".join(sorted(k.strip().lower() for k in row["canonical_salts_key"].split("+") if k.strip()))
            notif = row["gazette_notification"].strip()
            banned_map[key] = notif
            rows_to_insert.append(
                (
                    row["fdc_combination"].strip(),
                    key,
                    notif,
                    row["ban_date"].strip(),
                    row["reason"].strip(),
                    row["source_url"].strip(),
                )
            )
    conn.executemany(
        """
        INSERT INTO banned_fdcs (
            fdc_combination, canonical_salts_key, gazette_notification,
            ban_date, reason, source_url
        ) VALUES (?, ?, ?, ?, ?, ?)
        """,
        rows_to_insert,
    )
    return banned_map


def load_triple_fdcs_rows(banned_map: dict[str, str]) -> list[tuple[Any, ...]]:
    rows: list[tuple[Any, ...]] = []
    with TRIPLE_FDCS_CSV.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        for row in reader:
            salts = json.loads(row["salts_json"])
            key = canonical_salts_key(salts)
            ban_ref = banned_map.get(key)
            rows.append(
                (
                    row["brand_name"].strip(),
                    normalize_brand(row["brand_name"]),
                    row["manufacturer"].strip(),
                    float(row["price_inr"]) if row["price_inr"] else None,
                    0,
                    row["dosage_form"].strip(),
                    row["pack_size_label"].strip(),
                    json.dumps(salts, separators=(",", ":")),
                    row["salts_display"].strip(),
                    len(salts),
                    1 if ban_ref else 0,
                    ban_ref,
                    row["source_provenance"].strip(),
                )
            )
    return rows


def core_demo_catalog(banned_map: dict[str, str]) -> list[tuple[Any, ...]]:
    """Core Indian inpatient/OPD brand catalog including all Ramesh Uncle & PoC test brands."""
    # tuple: (brand_name, manufacturer, form, pack, price, salts_list, source_provenance)
    specs: list[tuple[str, str, str, str, float, list[dict[str, Any]], str]] = [
        # --- Ramesh Uncle Golden Fixture Brands ---
        (
            "Telma-AM",
            "Glenmark Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            225.0,
            [make_salt_component("Telmisartan", 40.0, "mg"), make_salt_component("Amlodipine", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Glycomet-GP2",
            "USV Pvt Ltd",
            "tablet",
            "strip of 15 tablets",
            178.0,
            [make_salt_component("Glimepiride", 2.0, "mg"), make_salt_component("Metformin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Thyronorm 50",
            "Abbott India Ltd",
            "tablet",
            "bottle of 120 tablets",
            210.0,
            [make_salt_component("Levothyroxine", 50.0, "mcg")],
            "indian_medicine_dataset",
        ),
        (
            "Ecosprin 75",
            "USV Pvt Ltd",
            "tablet",
            "strip of 14 tablets",
            5.5,
            [make_salt_component("Aspirin", 75.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Pan-D",
            "Alkem Laboratories Ltd",
            "capsule",
            "strip of 15 capsules",
            199.0,
            [make_salt_component("Pantoprazole", 40.0, "mg"), make_salt_component("Domperidone", 30.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Combiflam",
            "Sanofi India Ltd",
            "tablet",
            "strip of 20 tablets",
            45.0,
            [make_salt_component("Ibuprofen", 400.0, "mg"), make_salt_component("Paracetamol", 325.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Augmentin 625",
            "GlaxoSmithKline Pharmaceuticals Ltd",
            "tablet",
            "strip of 10 tablets",
            223.0,
            [make_salt_component("Amoxicillin", 500.0, "mg"), make_salt_component("Clavulanic Acid", 125.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Tazloc-40",
            "USV Pvt Ltd",
            "tablet",
            "strip of 15 tablets",
            122.0,
            [make_salt_component("Telmisartan", 40.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Amlong-5",
            "Micro Labs Ltd",
            "tablet",
            "strip of 15 tablets",
            44.0,
            [make_salt_component("Amlodipine", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Pantocid-D",
            "Sun Pharmaceutical Industries Ltd",
            "capsule",
            "strip of 15 capsules",
            205.0,
            [make_salt_component("Pantoprazole", 40.0, "mg"), make_salt_component("Domperidone", 30.0, "mg")],
            "indian_medicine_dataset",
        ),
        # --- Additional Core Indian Hospital & Test Brands ---
        (
            "Pantocid-DSR",
            "Sun Pharmaceutical Industries Ltd",
            "capsule",
            "strip of 15 capsules",
            210.0,
            [make_salt_component("Pantoprazole", 40.0, "mg"), make_salt_component("Domperidone", 30.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Ecosprin-AV 75",
            "USV Pvt Ltd",
            "capsule",
            "strip of 15 capsules",
            58.0,
            [make_salt_component("Aspirin", 75.0, "mg"), make_salt_component("Atorvastatin", 10.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Ecosprin-AV 75/20",
            "USV Pvt Ltd",
            "capsule",
            "strip of 15 capsules",
            76.0,
            [make_salt_component("Aspirin", 75.0, "mg"), make_salt_component("Atorvastatin", 20.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Zoryl-M2 Forte",
            "Intas Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            194.0,
            [make_salt_component("Glimepiride", 2.0, "mg"), make_salt_component("Metformin", 1000.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Metpure-AM",
            "Emcure Pharmaceuticals Ltd",
            "tablet",
            "strip of 10 tablets",
            145.0,
            [make_salt_component("Amlodipine", 5.0, "mg"), make_salt_component("Metoprolol Succinate", 50.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Dolo 650",
            "Micro Labs Ltd",
            "tablet",
            "strip of 15 tablets",
            33.0,
            [make_salt_component("Paracetamol", 650.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Crocin 650",
            "GlaxoSmithKline Consumer Healthcare",
            "tablet",
            "strip of 15 tablets",
            32.0,
            [make_salt_component("Paracetamol", 650.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Calpol 500",
            "GlaxoSmithKline Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            16.0,
            [make_salt_component("Paracetamol", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Calpol 650",
            "GlaxoSmithKline Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            31.0,
            [make_salt_component("Paracetamol", 650.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Thyronorm 25",
            "Abbott India Ltd",
            "tablet",
            "bottle of 120 tablets",
            175.0,
            [make_salt_component("Levothyroxine", 25.0, "mcg")],
            "indian_medicine_dataset",
        ),
        (
            "Thyronorm 100",
            "Abbott India Ltd",
            "tablet",
            "bottle of 120 tablets",
            235.0,
            [make_salt_component("Levothyroxine", 100.0, "mcg")],
            "indian_medicine_dataset",
        ),
        (
            "Eltroxin 50",
            "GlaxoSmithKline Pharmaceuticals Ltd",
            "tablet",
            "bottle of 120 tablets",
            188.0,
            [make_salt_component("Levothyroxine", 50.0, "mcg")],
            "indian_medicine_dataset",
        ),
        (
            "Telma 40",
            "Glenmark Pharmaceuticals Ltd",
            "tablet",
            "strip of 30 tablets",
            350.0,
            [make_salt_component("Telmisartan", 40.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Telma H",
            "Glenmark Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            255.0,
            [make_salt_component("Telmisartan", 40.0, "mg"), make_salt_component("Hydrochlorothiazide", 12.5, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Stamlo 5",
            "Dr. Reddy's Laboratories Ltd",
            "tablet",
            "strip of 15 tablets",
            48.0,
            [make_salt_component("Amlodipine", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Losar 50",
            "Unichem Laboratories Ltd",
            "tablet",
            "strip of 15 tablets",
            115.0,
            [make_salt_component("Losartan", 50.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Enam 5",
            "Dr. Reddy's Laboratories Ltd",
            "tablet",
            "strip of 15 tablets",
            64.0,
            [make_salt_component("Enalapril", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Cardace 5",
            "Sanofi India Ltd",
            "tablet",
            "strip of 15 tablets",
            135.0,
            [make_salt_component("Ramipril", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Metolar XR 50",
            "Cipla Ltd",
            "capsule",
            "strip of 15 capsules",
            105.0,
            [make_salt_component("Metoprolol Succinate", 50.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Aten 50",
            "Zydus Healthcare Ltd",
            "tablet",
            "strip of 14 tablets",
            32.0,
            [make_salt_component("Atenolol", 50.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Dilzem 30",
            "Torrent Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            42.0,
            [make_salt_component("Diltiazem", 30.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Aldactone 25",
            "RPG Life Sciences Ltd",
            "tablet",
            "strip of 15 tablets",
            36.0,
            [make_salt_component("Spironolactone", 25.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Lasix 40",
            "Sanofi India Ltd",
            "tablet",
            "strip of 15 tablets",
            14.0,
            [make_salt_component("Furosemide", 40.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Sorbitrate 5",
            "Abbott India Ltd",
            "tablet",
            "strip of 50 tablets",
            48.0,
            [make_salt_component("Isosorbide Dinitrate", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Viagra 50",
            "Pfizer Ltd",
            "tablet",
            "strip of 4 tablets",
            1200.0,
            [make_salt_component("Sildenafil", 50.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Atorva 10",
            "Zydus Healthcare Ltd",
            "tablet",
            "strip of 15 tablets",
            98.0,
            [make_salt_component("Atorvastatin", 10.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Rosuvas 10",
            "Sun Pharmaceutical Industries Ltd",
            "tablet",
            "strip of 15 tablets",
            245.0,
            [make_salt_component("Rosuvastatin", 10.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Clopivas 75",
            "Cipla Ltd",
            "tablet",
            "strip of 15 tablets",
            126.0,
            [make_salt_component("Clopidogrel", 75.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Clopitab-A 75",
            "Lupin Ltd",
            "capsule",
            "strip of 15 capsules",
            110.0,
            [make_salt_component("Clopidogrel", 75.0, "mg"), make_salt_component("Aspirin", 75.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Warf 5",
            "Cipla Ltd",
            "tablet",
            "strip of 30 tablets",
            72.0,
            [make_salt_component("Warfarin", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Acitrom 2",
            "Abbott India Ltd",
            "tablet",
            "strip of 30 tablets",
            280.0,
            [make_salt_component("Acenocoumarol", 2.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Glycomet 500 SR",
            "USV Pvt Ltd",
            "tablet",
            "strip of 20 tablets",
            48.0,
            [make_salt_component("Metformin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Amaryl 2",
            "Sanofi India Ltd",
            "tablet",
            "strip of 30 tablets",
            210.0,
            [make_salt_component("Glimepiride", 2.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Diamicron XR 60",
            "Serdia Pharmaceuticals India Pvt Ltd",
            "tablet",
            "strip of 15 tablets",
            240.0,
            [make_salt_component("Gliclazide", 60.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Glynase 5",
            "USV Pvt Ltd",
            "tablet",
            "strip of 15 tablets",
            22.0,
            [make_salt_component("Glipizide", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Omez 20",
            "Dr. Reddy's Laboratories Ltd",
            "capsule",
            "strip of 20 capsules",
            62.0,
            [make_salt_component("Omeprazole", 20.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Pan 40",
            "Alkem Laboratories Ltd",
            "tablet",
            "strip of 15 tablets",
            155.0,
            [make_salt_component("Pantoprazole", 40.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Razo-D",
            "Dr. Reddy's Laboratories Ltd",
            "capsule",
            "strip of 15 capsules",
            218.0,
            [make_salt_component("Rabeprazole", 20.0, "mg"), make_salt_component("Domperidone", 30.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Brufen 400",
            "Abbott India Ltd",
            "tablet",
            "strip of 15 tablets",
            24.0,
            [make_salt_component("Ibuprofen", 400.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Voveran SR 100",
            "Novartis India Ltd",
            "tablet",
            "strip of 15 tablets",
            156.0,
            [make_salt_component("Diclofenac", 100.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Zerodol-P",
            "Ipca Laboratories Ltd",
            "tablet",
            "strip of 10 tablets",
            66.0,
            [make_salt_component("Aceclofenac", 100.0, "mg"), make_salt_component("Paracetamol", 325.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Azithral 500",
            "Alembic Pharmaceuticals Ltd",
            "tablet",
            "strip of 5 tablets",
            119.0,
            [make_salt_component("Azithromycin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Claribid 500",
            "Abbott India Ltd",
            "tablet",
            "strip of 10 tablets",
            320.0,
            [make_salt_component("Clarithromycin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Cifran 500",
            "Sun Pharmaceutical Industries Ltd",
            "tablet",
            "strip of 10 tablets",
            48.0,
            [make_salt_component("Ciprofloxacin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Levoflox 500",
            "Cipla Ltd",
            "tablet",
            "strip of 10 tablets",
            98.0,
            [make_salt_component("Levofloxacin", 500.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Folitrax 7.5",
            "Ipca Laboratories Ltd",
            "tablet",
            "strip of 10 tablets",
            102.0,
            [make_salt_component("Methotrexate", 7.5, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Bactrim DS",
            "Abbott India Ltd",
            "tablet",
            "strip of 10 tablets",
            28.0,
            [make_salt_component("Sulfamethoxazole", 800.0, "mg"), make_salt_component("Trimethoprim", 160.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Montair LC",
            "Cipla Ltd",
            "tablet",
            "strip of 15 tablets",
            310.0,
            [make_salt_component("Montelukast", 10.0, "mg"), make_salt_component("Levocetirizine", 5.0, "mg")],
            "indian_medicine_dataset",
        ),
        (
            "Cetzine",
            "GlaxoSmithKline Pharmaceuticals Ltd",
            "tablet",
            "strip of 15 tablets",
            28.0,
            [make_salt_component("Cetirizine", 10.0, "mg")],
            "indian_medicine_dataset",
        ),
        # --- CDSCO Section 26A Banned FDC Sample Brands ---
        (
            "Nicip Plus",
            "Cipla Ltd",
            "tablet",
            "strip of 10 tablets",
            68.0,
            [make_salt_component("Nimesulide", 100.0, "mg"), make_salt_component("Paracetamol", 325.0, "mg")],
            "cdsco_banned_fdcs_curated",
        ),
        (
            "Phensedyl Cough Syrup",
            "Abbott Healthcare Pvt Ltd",
            "syrup",
            "bottle of 100 ml",
            142.0,
            [make_salt_component("Chlorpheniramine Maleate", 4.0, "mg"), make_salt_component("Codeine", 10.0, "mg")],
            "cdsco_banned_fdcs_curated",
        ),
        (
            "Amoxibrom",
            "Sample Curated Legacy Brand",
            "capsule",
            "strip of 10 capsules",
            85.0,
            [make_salt_component("Amoxicillin", 250.0, "mg"), make_salt_component("Bromhexine", 8.0, "mg")],
            "cdsco_banned_fdcs_curated",
        ),
        (
            "Bro-Salbutamol",
            "Sample Curated Legacy Brand",
            "tablet",
            "strip of 10 tablets",
            34.0,
            [make_salt_component("Salbutamol", 2.0, "mg"), make_salt_component("Bromhexine", 4.0, "mg")],
            "cdsco_banned_fdcs_curated",
        ),
    ]

    rows: list[tuple[Any, ...]] = []
    for brand, mfg, form, pack, price, salts, provenance in specs:
        key = canonical_salts_key(salts)
        ban_ref = banned_map.get(key)
        rows.append(
            (
                brand,
                normalize_brand(brand),
                mfg,
                price,
                1 if ban_ref else 0,
                form,
                pack,
                json.dumps(salts, separators=(",", ":")),
                format_salts_display(salts),
                len(salts),
                1 if ban_ref else 0,
                ban_ref,
                provenance,
            )
        )
    return rows


def write_metadata(conn: sqlite3.Connection, db_version: str) -> dict[str, str]:
    drug_count = conn.execute("SELECT COUNT(*) FROM drugs").fetchone()[0]
    triple_fdc_count = conn.execute("SELECT COUNT(*) FROM drugs WHERE salt_count >= 3").fetchone()[0]
    banned_fdc_count = conn.execute("SELECT COUNT(*) FROM banned_fdcs").fetchone()[0]
    built_at = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    meta = {
        "schema_version": SCHEMA_VERSION,
        "db_version": db_version,
        "built_at_utc": built_at,
        "drug_count": str(drug_count),
        "triple_fdc_count": str(triple_fdc_count),
        "banned_fdc_count": str(banned_fdc_count),
    }
    conn.executemany(
        "INSERT OR REPLACE INTO db_metadata (key, value) VALUES (?, ?)",
        list(meta.items()),
    )
    return meta


def build_demo(output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    if output_path.exists():
        output_path.unlink()

    conn = sqlite3.connect(str(output_path))
    try:
        create_schema(conn)
        banned_map = load_banned_fdcs(conn)
        triple_rows = load_triple_fdcs_rows(banned_map)
        core_rows = core_demo_catalog(banned_map)

        # Deduplicate by normalized_brand (curated triple_fdcs_patch takes priority)
        seen_brands: set[str] = set()
        final_rows: list[tuple[Any, ...]] = []
        for r in triple_rows + core_rows:
            norm = r[1]
            if norm in seen_brands:
                continue
            seen_brands.add(norm)
            final_rows.append(r)

        conn.executemany(
            """
            INSERT INTO drugs (
                brand_name, normalized_brand, manufacturer, price_inr,
                is_discontinued, dosage_form, pack_size_label, salts_json,
                salts_display, salt_count, is_banned_fdc, ban_notification_ref,
                source_provenance
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            final_rows,
        )
        conn.execute("INSERT INTO drugs_fts(drugs_fts) VALUES('rebuild');")
        meta = write_metadata(conn, "demo-2026.12.15")
        conn.commit()
        conn.execute("VACUUM;")
    finally:
        conn.close()

    size_kb = output_path.stat().st_size / 1024.0
    print(
        f"[NIJOUSH] Built demo DB at {output_path} ({size_kb:.1f} KB) | "
        f"drugs={meta['drug_count']}, triple_fdc={meta['triple_fdc_count']}, banned_fdc={meta['banned_fdc_count']}"
    )


def download_full_dataset(force: bool = False) -> Path:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    if RAW_DATASET_CSV.exists() and not force:
        print(f"[NIJOUSH] Using existing raw dataset at {RAW_DATASET_CSV}")
        return RAW_DATASET_CSV
    print(f"[NIJOUSH] Downloading {FULL_DATASET_URL} -> {RAW_DATASET_CSV}")
    urllib.request.urlretrieve(FULL_DATASET_URL, str(RAW_DATASET_CSV))
    return RAW_DATASET_CSV


def build_full(output_path: Path, force_download: bool = False) -> None:
    csv_path = download_full_dataset(force=force_download)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    if output_path.exists():
        output_path.unlink()

    conn = sqlite3.connect(str(output_path))
    try:
        create_schema(conn)
        banned_map = load_banned_fdcs(conn)
        triple_rows = load_triple_fdcs_rows(banned_map)
        curated_norms = {r[1] for r in triple_rows}

        conn.executemany(
            """
            INSERT INTO drugs (
                brand_name, normalized_brand, manufacturer, price_inr,
                is_discontinued, dosage_form, pack_size_label, salts_json,
                salts_display, salt_count, is_banned_fdc, ban_notification_ref,
                source_provenance
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            triple_rows,
        )

        batch: list[tuple[Any, ...]] = []
        with csv_path.open("r", encoding="utf-8", errors="replace", newline="") as f:
            reader = csv.DictReader(f)
            for row in reader:
                brand = (row.get("name") or "").strip()
                if not brand:
                    continue
                norm = normalize_brand(brand)
                if norm in curated_norms:
                    continue
                salts = []
                for col in ("short_composition1", "short_composition2"):
                    parsed = parse_short_composition(row.get(col) or "")
                    if parsed:
                        salts.append(parsed)
                if not salts:
                    continue

                price_raw = (row.get("price(₹)") or row.get("price") or "").strip()
                try:
                    price = float(price_raw) if price_raw else None
                except ValueError:
                    price = None

                disc_raw = (row.get("Is_discontinued") or "").strip().lower()
                is_disc = 1 if disc_raw in ("true", "1", "yes") else 0
                pack = (row.get("pack_size_label") or "").strip()
                mfg = (row.get("manufacturer_name") or "").strip()
                key = canonical_salts_key(salts)
                ban_ref = banned_map.get(key)

                batch.append(
                    (
                        brand,
                        norm,
                        mfg,
                        price,
                        is_disc,
                        normalize_dosage_form(pack, brand),
                        pack,
                        json.dumps(salts, separators=(",", ":")),
                        format_salts_display(salts),
                        len(salts),
                        1 if ban_ref else 0,
                        ban_ref,
                        "indian_medicine_dataset",
                    )
                )
                if len(batch) >= 10000:
                    conn.executemany(
                        """
                        INSERT INTO drugs (
                            brand_name, normalized_brand, manufacturer, price_inr,
                            is_discontinued, dosage_form, pack_size_label, salts_json,
                            salts_display, salt_count, is_banned_fdc, ban_notification_ref,
                            source_provenance
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        batch,
                    )
                    batch.clear()

            if batch:
                conn.executemany(
                    """
                    INSERT INTO drugs (
                        brand_name, normalized_brand, manufacturer, price_inr,
                        is_discontinued, dosage_form, pack_size_label, salts_json,
                        salts_display, salt_count, is_banned_fdc, ban_notification_ref,
                        source_provenance
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    batch,
                )

        conn.execute("INSERT INTO drugs_fts(drugs_fts) VALUES('rebuild');")
        meta = write_metadata(conn, "full-2026.12.15")
        conn.commit()
    finally:
        conn.close()

    size_mb = output_path.stat().st_size / (1024.0 * 1024.0)
    print(
        f"[NIJOUSH] Built full DB at {output_path} ({size_mb:.2f} MB) | "
        f"drugs={meta['drug_count']}, triple_fdc={meta['triple_fdc_count']}, banned_fdc={meta['banned_fdc_count']}"
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Build NIJOUSH offline SQLite FTS5 drug database.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--build-demo", action="store_true", help="Build compact offline demo_subset.db")
    group.add_argument("--build-full", action="store_true", help="Download Indian-Medicine-Dataset and build full DB")
    parser.add_argument("--output", type=Path, default=None, help="Optional custom output .db path")
    parser.add_argument("--force-download", action="store_true", help="Re-download raw CSV in --build-full mode")
    args = parser.parse_args(argv)

    if args.build_demo:
        build_demo(args.output or DEFAULT_DEMO_DB)
    elif args.build_full:
        build_full(args.output or DEFAULT_FULL_DB, force_download=args.force_download)
    return 0


if __name__ == "__main__":
    sys.exit(main())
