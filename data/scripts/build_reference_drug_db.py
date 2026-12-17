#!/usr/bin/env python3
"""
NIJOUSH Real Reference Drug Database Builder (nijoush_drugs.db).

Downloads the full MIT-licensed Indian-Medicine-Dataset (~253,973 rows),
merges curated 3/4-drug FDCs, CDSCO Section 26A banned FDCs, and Tier-1
clinical safety rules into a normalized SQLite + FTS5 database.
"""

from __future__ import annotations

import csv
import datetime as dt
import json
import re
import sqlite3
import sys
import urllib.request
from pathlib import Path
from typing import Any

# Reuse verified canonicalizers & parsers from build_drug_db.py
SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
import build_drug_db as legacy  # noqa: E402

REPO_ROOT = SCRIPT_DIR.parents[1]
CURATED_DIR = REPO_ROOT / "data" / "curated"
RAW_DIR = REPO_ROOT / "data" / "raw"

FULL_DATASET_URL = legacy.FULL_DATASET_URL
RAW_DATASET_CSV = RAW_DIR / "indian_medicine_data.csv"
TRIPLE_FDCS_CSV = CURATED_DIR / "triple_fdcs_patch.csv"
BANNED_FDCS_CSV = CURATED_DIR / "cdsco_banned_fdcs_curated.csv"
SAFETY_RULES_JSON = CURATED_DIR / "tier1_safety_rules.json"
DEFAULT_OUTPUT_DB = REPO_ROOT / "data" / "nijoush_drugs.db"

DB_VERSION = "2026.12.17-full"


def compute_mg_equivalent(strength_val: float | None, unit: str | None) -> float | None:
    if strength_val is None or not unit:
        return None
    u = unit.strip().lower()
    if u == "mg":
        return round(strength_val, 6)
    if u in ("mcg", "ug"):
        return round(strength_val / 1000.0, 6)
    if u in ("g", "gm", "gms"):
        return round(strength_val * 1000.0, 6)
    # Non-mass units (ml, IU, %, w/v, etc.) cannot be converted to mg
    return None


def parse_composition_salts(raw_comp: str) -> list[dict[str, Any]]:
    """Parse one or more salts from raw composition string."""
    if not raw_comp or not raw_comp.strip():
        return []
    parts = [p.strip() for p in re.split(r"\s*\+\s*", raw_comp) if p.strip()]
    salts: list[dict[str, Any]] = []
    for part in parts:
        parsed = legacy.parse_short_composition(part)
        if not parsed:
            continue
        unit = parsed.get("unit") or "mg"
        raw_val = parsed.get("strength_mg")
        # In legacy.parse_short_composition, strength_mg is already converted for mcg/g.
        # Recover exact numeric strength in original unit for normalized drug_salts storage.
        u_low = unit.lower()
        if raw_val is not None:
            if u_low in ("mcg", "ug"):
                orig_val = round(raw_val * 1000.0, 6)
            elif u_low in ("g", "gm", "gms"):
                orig_val = round(raw_val / 1000.0, 6)
            else:
                orig_val = round(raw_val, 6)
        else:
            orig_val = None
        mg_eq = compute_mg_equivalent(orig_val, unit)
        salts.append(
            {
                "salt_name": parsed["salt_name"],
                "canonical_salt": parsed["canonical_salt"],
                "atc_class": parsed["atc_class"],
                "strength_value": orig_val,
                "unit": unit,
                "mg_equivalent": mg_eq,
                "display_strength": parsed["display_strength"],
            }
        )
    return salts


def create_schema(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        PRAGMA journal_mode = DELETE;
        PRAGMA foreign_keys = ON;

        CREATE TABLE drugs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            brand_name TEXT NOT NULL,
            normalized_brand TEXT NOT NULL,
            manufacturer TEXT,
            pack_size TEXT,
            is_discontinued INTEGER NOT NULL DEFAULT 0,
            is_cdsco_banned INTEGER NOT NULL DEFAULT 0,
            ban_notification_ref TEXT,
            raw_composition TEXT NOT NULL,
            salts_display TEXT NOT NULL,
            salt_count INTEGER NOT NULL,
            source_provenance TEXT NOT NULL
        );

        CREATE INDEX idx_drugs_normalized_brand ON drugs(normalized_brand);
        CREATE INDEX idx_drugs_banned ON drugs(is_cdsco_banned);

        CREATE TABLE drug_salts (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            drug_id INTEGER NOT NULL REFERENCES drugs(id) ON DELETE CASCADE,
            salt_name TEXT NOT NULL,
            canonical_salt TEXT NOT NULL,
            atc_class TEXT NOT NULL,
            strength_value REAL,
            unit TEXT,
            mg_equivalent REAL,
            display_strength TEXT
        );

        CREATE INDEX idx_drug_salts_drug_id ON drug_salts(drug_id);
        CREATE INDEX idx_drug_salts_canonical ON drug_salts(canonical_salt);

        CREATE VIRTUAL TABLE drugs_fts USING fts4(
            brand_name,
            normalized_brand,
            salts_display,
            content='drugs',
            tokenize=unicode61 "remove_diacritics=2" "tokenchars=-"
        );

        CREATE TABLE banned_fdcs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            canonical_salts_key TEXT NOT NULL UNIQUE,
            combination_display TEXT NOT NULL,
            gazette_ref TEXT NOT NULL,
            ban_date TEXT NOT NULL,
            reason TEXT NOT NULL
        );

        CREATE TABLE safety_rules (
            rule_id TEXT PRIMARY KEY,
            rule_type TEXT NOT NULL,
            severity TEXT NOT NULL,
            title TEXT NOT NULL,
            trigger_json TEXT NOT NULL,
            clinical_rationale TEXT NOT NULL,
            recommended_action TEXT NOT NULL,
            source_citation TEXT NOT NULL
        );

        CREATE TABLE db_metadata (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
        """
    )


def download_full_dataset(force: bool = False) -> Path:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    if RAW_DATASET_CSV.exists() and not force:
        size_mb = RAW_DATASET_CSV.stat().st_size / (1024.0 * 1024.0)
        if size_mb > 10.0:
            print(f"[NIJOUSH] Using existing real dataset: {RAW_DATASET_CSV} ({size_mb:.2f} MB)")
            return RAW_DATASET_CSV
    print(f"[NIJOUSH] Downloading full dataset from {FULL_DATASET_URL} ...")
    req = urllib.request.Request(FULL_DATASET_URL, headers={"User-Agent": "NIJOUSH-Builder/1.0"})
    with urllib.request.urlopen(req, timeout=120) as resp, RAW_DATASET_CSV.open("wb") as out:
        while True:
            chunk = resp.read(1024 * 256)
            if not chunk:
                break
            out.write(chunk)
    size_mb = RAW_DATASET_CSV.stat().st_size / (1024.0 * 1024.0)
    print(f"[NIJOUSH] Downloaded {RAW_DATASET_CSV} ({size_mb:.2f} MB)")
    return RAW_DATASET_CSV


def load_banned_fdcs(conn: sqlite3.Connection) -> dict[str, str]:
    banned_map: dict[str, str] = {}
    with BANNED_FDCS_CSV.open("r", encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            key = (row.get("canonical_salts_key") or "").strip().lower()
            ref = (row.get("gazette_notification") or row.get("gazette_ref") or "").strip()
            if not key:
                continue
            banned_map[key] = ref
            conn.execute(
                """
                INSERT INTO banned_fdcs (
                    canonical_salts_key, combination_display, gazette_ref, ban_date, reason
                ) VALUES (?, ?, ?, ?, ?)
                """,
                (
                    key,
                    (row.get("fdc_combination") or row.get("combination_display") or "").strip(),
                    ref,
                    (row.get("ban_date") or "").strip(),
                    (row.get("reason") or "").strip(),
                ),
            )
    return banned_map


def load_safety_rules(conn: sqlite3.Connection) -> int:
    data = json.loads(SAFETY_RULES_JSON.read_text(encoding="utf-8"))
    rules = data.get("rules") if isinstance(data, dict) else data
    count = 0
    for r in rules:
        rule_id = r.get("rule_id") or r.get("id")
        rule_type = r.get("rule_type") or r.get("category") or "TIER1_RULE"
        severity = r.get("severity") or "CRITICAL"
        title = r.get("title") or rule_id
        rationale = r.get("clinical_rationale") or r.get("rationale") or r.get("description") or ""
        action = r.get("recommended_action") or r.get("action") or ""
        source = r.get("source_citation") or r.get("provenance") or "tier1_safety_rules.json"
        trigger = {
            k: v
            for k, v in r.items()
            if k
            not in (
                "rule_id",
                "id",
                "rule_type",
                "category",
                "severity",
                "title",
                "clinical_rationale",
                "rationale",
                "description",
                "recommended_action",
                "action",
                "source_citation",
                "provenance",
            )
        }
        conn.execute(
            """
            INSERT INTO safety_rules (
                rule_id, rule_type, severity, title, trigger_json,
                clinical_rationale, recommended_action, source_citation
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                rule_id,
                rule_type,
                severity,
                title,
                json.dumps(trigger, separators=(",", ":")),
                rationale,
                action,
                source,
            ),
        )
        count += 1
    return count


def insert_drug_with_salts(
    cur: sqlite3.Cursor,
    brand: str,
    norm: str,
    mfg: str,
    pack: str,
    is_disc: int,
    is_banned: int,
    ban_ref: str | None,
    raw_comp: str,
    salts: list[dict[str, Any]],
    provenance: str,
) -> None:
    salts_display = " + ".join(
        f"{s['salt_name']} ({s['display_strength']})" if s.get("display_strength") else s["salt_name"]
        for s in salts
    )
    cur.execute(
        """
        INSERT INTO drugs (
            brand_name, normalized_brand, manufacturer, pack_size,
            is_discontinued, is_cdsco_banned, ban_notification_ref,
            raw_composition, salts_display, salt_count, source_provenance
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            brand,
            norm,
            mfg,
            pack,
            is_disc,
            is_banned,
            ban_ref,
            raw_comp,
            salts_display,
            len(salts),
            provenance,
        ),
    )
    drug_id = cur.lastrowid
    cur.executemany(
        """
        INSERT INTO drug_salts (
            drug_id, salt_name, canonical_salt, atc_class,
            strength_value, unit, mg_equivalent, display_strength
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        [
            (
                drug_id,
                s["salt_name"],
                s["canonical_salt"],
                s["atc_class"],
                s["strength_value"],
                s["unit"],
                s["mg_equivalent"],
                s["display_strength"],
            )
            for s in salts
        ],
    )


def build_reference_db(output_path: Path = DEFAULT_OUTPUT_DB, force_download: bool = False) -> None:
    csv_path = download_full_dataset(force=force_download)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    if output_path.exists():
        output_path.unlink()

    conn = sqlite3.connect(str(output_path))
    try:
        create_schema(conn)
        banned_map = load_banned_fdcs(conn)
        safety_count = load_safety_rules(conn)

        cur = conn.cursor()
        curated_norms: set[str] = set()

        # 1. Insert curated 3-/4-drug FDCs first so multi-salt combos are authoritative
        triple_fdcs_inserted = 0
        with TRIPLE_FDCS_CSV.open("r", encoding="utf-8", newline="") as f:
            for row in csv.DictReader(f):
                brand = (row.get("brand_name") or "").strip()
                if not brand:
                    continue
                norm = legacy.normalize_brand(brand)
                curated_norms.add(norm)
                raw_salts_json = (row.get("salts_json") or "").strip()
                raw_comp = (row.get("salts_display") or "").strip()
                salts = []
                if raw_salts_json:
                    for s in json.loads(raw_salts_json):
                        unit = s.get("unit") or "mg"
                        raw_mg = s.get("strength_mg")
                        u_low = unit.lower()
                        if raw_mg is not None:
                            if u_low in ("mcg", "ug"):
                                orig_val = round(float(raw_mg) * 1000.0, 6)
                            elif u_low in ("g", "gm", "gms"):
                                orig_val = round(float(raw_mg) / 1000.0, 6)
                            else:
                                orig_val = round(float(raw_mg), 6)
                        else:
                            orig_val = None
                        salts.append(
                            {
                                "salt_name": s["salt_name"],
                                "canonical_salt": s["canonical_salt"],
                                "atc_class": s.get("atc_class") or "UNKNOWN",
                                "strength_value": orig_val,
                                "unit": unit,
                                "mg_equivalent": compute_mg_equivalent(orig_val, unit),
                                "display_strength": s.get("display_strength") or "",
                            }
                        )
                elif raw_comp:
                    salts = parse_composition_salts(raw_comp)
                if not salts:
                    continue
                key = "+".join(sorted(s["canonical_salt"] for s in salts))
                ban_ref = banned_map.get(key)
                insert_drug_with_salts(
                    cur=cur,
                    brand=brand,
                    norm=norm,
                    mfg=(row.get("manufacturer") or "Indian Curated FDC").strip(),
                    pack=(row.get("pack_size_label") or "strip of 10 tablets").strip(),
                    is_disc=0,
                    is_banned=1 if ban_ref else 0,
                    ban_ref=ban_ref,
                    raw_comp=raw_comp,
                    salts=salts,
                    provenance=(row.get("source_provenance") or "triple_fdcs_patch").strip(),
                )
                triple_fdcs_inserted += 1

        # 2. Stream full Indian Medicine Dataset (~253,973 rows)
        csv_rows_read = 0
        csv_rows_inserted = 0
        with csv_path.open("r", encoding="utf-8", errors="replace", newline="") as f:
            reader = csv.DictReader(f)
            for row in reader:
                csv_rows_read += 1
                brand = (row.get("name") or "").strip()
                if not brand:
                    continue
                norm = legacy.normalize_brand(brand)
                if norm in curated_norms:
                    continue

                comp1 = (row.get("short_composition1") or "").strip()
                comp2 = (row.get("short_composition2") or "").strip()
                raw_comp = " + ".join(c for c in (comp1, comp2) if c)
                salts = []
                for c in (comp1, comp2):
                    if c:
                        salts.extend(parse_composition_salts(c))
                if not salts:
                    continue

                disc_raw = (row.get("Is_discontinued") or "").strip().lower()
                is_disc = 1 if disc_raw in ("true", "1", "yes") else 0
                pack = (row.get("pack_size_label") or "").strip()
                mfg = (row.get("manufacturer_name") or "").strip()
                key = "+".join(sorted(s["canonical_salt"] for s in salts))
                ban_ref = banned_map.get(key)

                insert_drug_with_salts(
                    cur=cur,
                    brand=brand,
                    norm=norm,
                    mfg=mfg,
                    pack=pack,
                    is_disc=is_disc,
                    is_banned=1 if ban_ref else 0,
                    ban_ref=ban_ref,
                    raw_comp=raw_comp,
                    salts=salts,
                    provenance="indian_medicine_dataset",
                )
                csv_rows_inserted += 1

        # 3. Rebuild FTS5 index
        conn.execute("INSERT INTO drugs_fts(drugs_fts) VALUES('rebuild');")

        # 4. Write metadata
        drugs_count = conn.execute("SELECT COUNT(*) FROM drugs;").fetchone()[0]
        salts_count = conn.execute("SELECT COUNT(*) FROM drug_salts;").fetchone()[0]
        fts_count = conn.execute("SELECT COUNT(*) FROM drugs_fts;").fetchone()[0]
        banned_drug_count = conn.execute("SELECT COUNT(*) FROM drugs WHERE is_cdsco_banned = 1;").fetchone()[0]
        meta = {
            "db_version": DB_VERSION,
            "built_at_utc": dt.datetime.now(dt.timezone.utc).isoformat(),
            "triple_fdcs_inserted": str(triple_fdcs_inserted),
            "csv_rows_read": str(csv_rows_read),
            "csv_rows_inserted": str(csv_rows_inserted),
            "drugs_count": str(drugs_count),
            "drug_salts_count": str(salts_count),
            "drugs_fts_count": str(fts_count),
            "banned_fdc_rules_count": str(len(banned_map)),
            "banned_drugs_flagged_count": str(banned_drug_count),
            "safety_rules_count": str(safety_count),
        }
        conn.executemany("INSERT INTO db_metadata (key, value) VALUES (?, ?);", list(meta.items()))
        conn.commit()
    finally:
        conn.close()

    size_mb = output_path.stat().st_size / (1024.0 * 1024.0)
    print(f"[NIJOUSH] Built {output_path} ({size_mb:.2f} MB)")
    print(json.dumps(meta, indent=2))


if __name__ == "__main__":
    build_reference_db()
