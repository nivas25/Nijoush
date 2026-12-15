#!/usr/bin/env python3
"""Comprehensive pytest suite for NIJOUSH Dataset & Deterministic Diff Engine (Milestone M2)."""

from __future__ import annotations

import json
import sqlite3
from pathlib import Path

import pytest

from nijoush_diff_engine import (
    DEFAULT_DB_PATH,
    DEFAULT_RULES_PATH,
    CapturedMedItem,
    MolecularDiffEngine,
    PatientContext,
    ReconciliationRequest,
    build_ramesh_uncle_request,
)


@pytest.fixture(scope="module")
def engine() -> MolecularDiffEngine:
    eng = MolecularDiffEngine(DEFAULT_DB_PATH, DEFAULT_RULES_PATH)
    yield eng
    eng.close()


def test_db_metadata_and_curated_counts() -> None:
    assert DEFAULT_DB_PATH.exists(), "demo_subset.db must exist"
    assert DEFAULT_DB_PATH.stat().st_size < 5 * 1024 * 1024, "demo_subset.db must be < 5 MB"

    conn = sqlite3.connect(str(DEFAULT_DB_PATH))
    try:
        meta = dict(conn.execute("SELECT key, value FROM db_metadata").fetchall())
        for req_key in (
            "schema_version",
            "db_version",
            "built_at_utc",
            "drug_count",
            "triple_fdc_count",
            "banned_fdc_count",
        ):
            assert req_key in meta
        assert meta["schema_version"] == "1.0.0"
        assert 30 <= int(meta["triple_fdc_count"]) <= 50
        assert int(meta["banned_fdc_count"]) >= 14
    finally:
        conn.close()

    rules_data = json.loads(DEFAULT_RULES_PATH.read_text(encoding="utf-8"))
    rules = rules_data["rules"]
    assert 20 <= len(rules) <= 30
    match_types = {r["match_type"] for r in rules}
    assert match_types == {
        "CLASS_PAIR",
        "ALLERGY_KEYWORD",
        "MAX_DAILY_DOSE",
        "SAME_CLASS_DUPLICATION",
        "CONDITION_CLASS_PAIR",
    }


def test_ramesh_uncle_golden_fixture(engine: MolecularDiffEngine) -> None:
    result = engine.reconcile(build_ramesh_uncle_request())
    assert result.schema_version == "1.0.0"
    assert result.nabh_ready is True
    assert result.summary_counts["needs_nurse_confirmation"] == 0
    assert result.summary_counts["unresolved_brands"] == 0

    types = [f.finding_type for f in result.diff_findings]
    assert "ALLERGY_CONFLICT" in types
    assert "SAFETY_INTERACTION" in types
    assert "OMITTED" in types
    assert "MATCHED" in types
    assert "NEWLY_ADDED" in types
    assert types.count("BRAND_SWITCH_EQUIVALENCE") == 2

    # Mutual exclusion: Telma-AM -> Tazloc-40 + Amlong-5 and Pan-D -> Pantocid-D must NOT emit false DUPLICATE_THERAPY
    assert "DUPLICATE_THERAPY" not in types

    # VOICE-only Combiflam must NOT emit OMITTED
    omitted_findings = [f for f in result.diff_findings if f.finding_type == "OMITTED"]
    assert len(omitted_findings) == 1
    assert omitted_findings[0].involved_salts == ["levothyroxine"]

    # Allergy conflict must cite Augmentin 625 / amoxicillin
    allergy_findings = [f for f in result.diff_findings if f.finding_type == "ALLERGY_CONFLICT"]
    assert len(allergy_findings) == 1
    assert allergy_findings[0].severity == "CRITICAL"
    assert allergy_findings[0].ui_color_token == "ROSE_CRIMSON"
    assert "amoxicillin" in allergy_findings[0].involved_salts

    # Safety interactions must cover Combiflam+Ecosprin GI bleed AND CKD+Combiflam
    safety_rule_ids = {
        f.provenance.source_id for f in result.diff_findings if f.finding_type == "SAFETY_INTERACTION"
    }
    assert "TIER1_NSAID_ANTIPLATELET_GI_BLEED" in safety_rule_ids
    assert "TIER1_CKD_NSAID_NEPHROTOXICITY" in safety_rule_ids

    # Brand switch overlaps
    assert result.summary_counts["brand_switch_overlaps"] == 2
    assert result.summary_counts["matched"] == 2
    assert result.summary_counts["newly_added"] == 1


def test_triple_fdcs_and_fts5_hyphen_sanitization(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-02 / Male 62y", 62, "M", [], ["hypertension", "type_2_diabetes"], 74.0),
        captured_items=[
            CapturedMedItem("H1", "HOME", "Telma-AMH OD", "Telma-AMH", "1 tab", 1.0, 0.95),
            CapturedMedItem("D1", "DISCHARGE", "Telmikind-AMH OD", "Telmikind-AMH", "1 tab", 1.0, 0.96),
            CapturedMedItem("D2", "DISCHARGE", "Tripride-2 OD", "Tripride-2", "1 tab", 1.0, 0.95),
            CapturedMedItem("V1", "VOICE", "Glimestar-PM2 OD", "Glimestar-PM2", "1 tab", 1.0, 0.94),
            CapturedMedItem("D3", "DISCHARGE", "Sinarest New BD", "Sinarest New", "1 tab", 2.0, 0.95),
            CapturedMedItem("D4", "DISCHARGE", "Grilinctus Syrup TDS", "Grilinctus Syrup", "5 ml", 3.0, 0.94),
        ],
    )
    res = engine.reconcile(req)
    resolved_by_id = {it.item_id: it for it in res.resolved_items}

    assert len(resolved_by_id["H1"].salts) == 3
    assert len(resolved_by_id["D2"].salts) == 3
    assert len(resolved_by_id["D4"].salts) == 4  # 4-drug respiratory FDC

    # Telma-AMH (HOME) == Telmikind-AMH (DISCHARGE) -> BRAND_SWITCH_EQUIVALENCE
    bsw = [f for f in res.diff_findings if f.finding_type == "BRAND_SWITCH_EQUIVALENCE"]
    assert len(bsw) == 1
    assert set(bsw[0].involved_salts) == {"telmisartan", "amlodipine", "hydrochlorothiazide"}

    # Tripride-2 (DISCHARGE) + Glimestar-PM2 (VOICE) -> 3 DUPLICATE_THERAPY findings
    dups = [f for f in res.diff_findings if f.finding_type == "DUPLICATE_THERAPY"]
    dup_salts = {s for f in dups for s in f.involved_salts}
    assert {"glimepiride", "metformin", "pioglitazone"}.issubset(dup_salts)


def test_cdsco_banned_fdc_alert(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-05 / Female 45y", 45, "F"),
        captured_items=[
            CapturedMedItem("D1", "DISCHARGE", "Nicip Plus BD", "Nicip Plus", "1 tab", 2.0, 0.95),
            CapturedMedItem("V1", "VOICE", "Phensedyl Cough Syrup TDS", "Phensedyl Cough Syrup", "5 ml", 3.0, 0.93),
        ],
    )
    res = engine.reconcile(req)
    banned = [f for f in res.diff_findings if f.finding_type == "BANNED_FDC_ALERT"]
    assert len(banned) == 2
    assert all(f.severity == "CRITICAL" for f in banned)
    assert all(f.provenance.source_type == "CDSCO_BANNED_LIST" for f in banned)
    notifs = {f.provenance.source_id for f in banned}
    assert "S.O. 2394(E)" in notifs
    assert "S.O. 2398(E)" in notifs


def test_paracetamol_max_daily_dose_over_4g(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-07 / Male 50y", 50, "M"),
        captured_items=[
            # 650 * 4 = 2600 mg
            CapturedMedItem("D1", "DISCHARGE", "Dolo 650 QID", "Dolo 650", "1 tab", 4.0, 0.97),
            # 500 * 3 = 1500 mg -> total 4100 mg/day > 4000 mg/day
            CapturedMedItem("V1", "VOICE", "Sinarest New TDS", "Sinarest New", "1 tab", 3.0, 0.94),
        ],
    )
    res = engine.reconcile(req)
    max_hits = [
        f for f in res.diff_findings if f.provenance.source_id == "TIER1_PARACETAMOL_MAX_DAILY_4G"
    ]
    assert len(max_hits) == 1
    assert max_hits[0].severity == "CRITICAL"
    assert "paracetamol" in max_hits[0].involved_salts


def test_frequency_defaults_to_1_when_null(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-08 / Female 38y", 38, "F"),
        captured_items=[
            # frequency_per_day is None -> defaults to 1.0 -> 650 mg (must NOT trigger >4000mg)
            CapturedMedItem("D1", "DISCHARGE", "Dolo 650 SOS", "Dolo 650", None, None, 0.98),
        ],
    )
    res = engine.reconcile(req)
    max_hits = [
        f for f in res.diff_findings if f.provenance.source_id == "TIER1_PARACETAMOL_MAX_DAILY_4G"
    ]
    assert len(max_hits) == 0


def test_dual_sulfonylurea_same_class_duplication(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-09 / Male 65y", 65, "M", [], ["type_2_diabetes"], 68.0),
        captured_items=[
            CapturedMedItem("D1", "DISCHARGE", "Glycomet-GP2 OD", "Glycomet-GP2", "1 tab", 1.0, 0.95),
            CapturedMedItem("D2", "DISCHARGE", "Diamicron XR 60 OD", "Diamicron XR 60", "1 tab", 1.0, 0.95),
        ],
    )
    res = engine.reconcile(req)
    scd = [f for f in res.diff_findings if f.finding_type == "SAME_CLASS_DUPLICATION"]
    assert len(scd) == 1
    assert scd[0].severity == "CRITICAL"
    assert set(scd[0].involved_salts) == {"glimepiride", "gliclazide"}


def test_ocr_confidence_gate_below_90_percent(engine: MolecularDiffEngine) -> None:
    unconfirmed = ReconciliationRequest(
        patient_context=PatientContext("Bed-10 / Female 70y", 70, "F"),
        captured_items=[
            CapturedMedItem("D1", "DISCHARGE", "Tazloc 40", "Tazloc-40", "1 tab", 1.0, 0.84, False, "crop_01.png"),
        ],
    )
    res1 = engine.reconcile(unconfirmed)
    assert res1.resolved_items[0].requires_nurse_confirmation is True
    assert res1.summary_counts["needs_nurse_confirmation"] == 1
    assert res1.nabh_ready is False

    confirmed = ReconciliationRequest(
        patient_context=PatientContext("Bed-10 / Female 70y", 70, "F"),
        captured_items=[
            CapturedMedItem("D1", "DISCHARGE", "Tazloc 40", "Tazloc-40", "1 tab", 1.0, 0.84, True, "crop_01.png"),
        ],
    )
    res2 = engine.reconcile(confirmed)
    assert res2.resolved_items[0].requires_nurse_confirmation is False
    assert res2.summary_counts["needs_nurse_confirmation"] == 0
    assert res2.nabh_ready is True


def test_unresolved_brand_fallback_no_hallucination(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-11 / Male 55y", 55, "M"),
        captured_items=[
            CapturedMedItem("D1", "DISCHARGE", "Xyzal-Fake-999 BD", "Xyzal-Fake-999", "1 tab", 2.0, 0.95),
        ],
    )
    res = engine.reconcile(req)
    item = res.resolved_items[0]
    assert item.resolution_method == "UNRESOLVED"
    assert item.salts == []
    assert item.provenance.verified is False
    assert item.provenance.source_type == "UNVERIFIED_BLOCKED"
    assert res.summary_counts["unresolved_brands"] == 1
    assert res.nabh_ready is False
    assert any(f.finding_type == "UNRESOLVED_BRAND" for f in res.diff_findings)


def test_dose_modified_mcg_to_mg_precision(engine: MolecularDiffEngine) -> None:
    req = ReconciliationRequest(
        patient_context=PatientContext("Bed-12 / Female 58y", 58, "F", [], ["hypothyroidism"]),
        captured_items=[
            CapturedMedItem("H1", "HOME", "Thyronorm 50 OD", "Thyronorm 50", "1 tab", 1.0, 0.96),
            CapturedMedItem("D1", "DISCHARGE", "Thyronorm 100 OD", "Thyronorm 100", "1 tab", 1.0, 0.96),
        ],
    )
    res = engine.reconcile(req)
    resolved_by_id = {it.item_id: it for it in res.resolved_items}
    assert resolved_by_id["H1"].salts[0].strength_mg == pytest.approx(0.05)
    assert resolved_by_id["H1"].salts[0].unit == "mcg"
    assert resolved_by_id["D1"].salts[0].strength_mg == pytest.approx(0.1)
    assert resolved_by_id["D1"].salts[0].unit == "mcg"

    mods = [f for f in res.diff_findings if f.finding_type == "DOSE_MODIFIED"]
    assert len(mods) == 1
    assert mods[0].involved_salts == ["levothyroxine"]


def test_provenance_fact_verifier_blocks_hallucinated_claims(engine: MolecularDiffEngine) -> None:
    ok_brand = engine.verifier.verify_brand_salts_claim("Telma-AM", ["telmisartan", "amlodipine"])
    assert ok_brand.verified is True
    assert ok_brand.source_type == "SQLITE_DRUG_DB"

    bad_brand = engine.verifier.verify_brand_salts_claim("Hallucinated-Pill-999", ["aspirin"])
    assert bad_brand.verified is False
    assert bad_brand.source_type == "UNVERIFIED_BLOCKED"

    mismatched_salts = engine.verifier.verify_brand_salts_claim("Telma-AM", ["warfarin"])
    assert mismatched_salts.verified is False
    assert mismatched_salts.source_type == "UNVERIFIED_BLOCKED"

    ok_rule = engine.verifier.verify_rule_claim("TIER1_NSAID_ANTIPLATELET_GI_BLEED")
    assert ok_rule.verified is True
    assert ok_rule.source_type == "TIER1_RULE"

    bad_rule = engine.verifier.verify_rule_claim("HALLUCINATED_RULE_XYZ")
    assert bad_rule.verified is False
    assert bad_rule.source_type == "UNVERIFIED_BLOCKED"


def test_build_drug_db_unit_conversions_and_csv_parser(tmp_path: Path) -> None:
    import sys

    scripts_dir = Path(__file__).resolve().parents[1] / "data" / "scripts"
    if str(scripts_dir) not in sys.path:
        sys.path.insert(0, str(scripts_dir))
    import build_drug_db as bdb

    s_mcg = bdb.parse_short_composition("Thyroxine Sodium (50mcg)")
    assert s_mcg is not None
    assert s_mcg["canonical_salt"] == "levothyroxine"
    assert s_mcg["strength_mg"] == pytest.approx(0.05)
    assert s_mcg["unit"] == "mcg"
    assert s_mcg["display_strength"] == "50 mcg"

    s_g = bdb.parse_short_composition("Amoxycillin (1g)")
    assert s_g is not None
    assert s_g["canonical_salt"] == "amoxicillin"
    assert s_g["strength_mg"] == pytest.approx(1000.0)
    assert s_g["unit"] == "g"

    s_iu = bdb.parse_short_composition("Vitamin D3 (60000IU)")
    assert s_iu is not None
    assert s_iu["strength_mg"] is None
    assert s_iu["unit"] == "IU"

    # Verify --build-demo builds cleanly to a temporary path with FTS5 working
    tmp_db = tmp_path / "test_demo.db"
    bdb.build_demo(tmp_db)
    assert tmp_db.exists()
    with MolecularDiffEngine(tmp_db, DEFAULT_RULES_PATH) as tmp_eng:
        row, method = tmp_eng.repo.resolve_brand("Telma-AMH")
        assert row is not None
        assert method == "EXACT"
        assert row["salt_count"] == 3


def test_fts5_injection_punctuation_and_empty_queries(engine: MolecularDiffEngine) -> None:
    """Gate 2 probe: FTS5 sanitization must never crash on operators, quotes, or empty input."""
    for safe_empty in ["", "   ", "---", "AND OR NOT", "O'Brien", "Telma-AM; DROP TABLE drugs;--", "NEAR(telma am)"]:
        row, method = engine.repo.resolve_brand(safe_empty)
        assert row is None
        assert method == "UNRESOLVED"

    row_duo, method_duo = engine.repo.resolve_brand("Augmentin 625 Duo")
    assert row_duo is not None and row_duo["brand_name"] == "Augmentin 625"
    assert method_duo == "FTS5"

    row_compact, method_compact = engine.repo.resolve_brand("TelmaAM")
    assert row_compact is not None and row_compact["brand_name"] == "Telma-AM"
    assert method_compact == "EXACT"


def test_egfr_boundary_59_9_vs_60_0(engine: MolecularDiffEngine) -> None:
    """Gate 2 boundary probe: eGFR < 60.0 triggers CKD+NSAID, eGFR == 60.0 does not."""
    req_below = ReconciliationRequest(
        PatientContext("Bed-CKD-59", 65, "M", [], [], 59.9),
        [CapturedMedItem("V1", "VOICE", "Combiflam", "Combiflam", "1 tab", 2.0, 0.95)],
    )
    res_below = engine.reconcile(req_below)
    assert any(f.provenance.source_id == "TIER1_CKD_NSAID_NEPHROTOXICITY" for f in res_below.diff_findings)

    req_at = ReconciliationRequest(
        PatientContext("Bed-CKD-60", 65, "M", [], [], 60.0),
        [CapturedMedItem("V1", "VOICE", "Combiflam", "Combiflam", "1 tab", 2.0, 0.95)],
    )
    res_at = engine.reconcile(req_at)
    assert not any(f.provenance.source_id == "TIER1_CKD_NSAID_NEPHROTOXICITY" for f in res_at.diff_findings)


def test_n_to_1_fdc_merge_equivalence(engine: MolecularDiffEngine) -> None:
    """Gate 2 probe: Tazloc-40 + Amlong-5 (HOME) consolidated to Telma-AM (DISCHARGE)."""
    req = ReconciliationRequest(
        PatientContext("Bed-Merge", 60, "M"),
        [
            CapturedMedItem("H1", "HOME", "Tazloc-40", "Tazloc-40", "1 tab", 1.0, 0.96),
            CapturedMedItem("H2", "HOME", "Amlong-5", "Amlong-5", "1 tab", 1.0, 0.96),
            CapturedMedItem("D1", "DISCHARGE", "Telma-AM", "Telma-AM", "1 tab", 1.0, 0.96),
        ],
    )
    res = engine.reconcile(req)
    bsw = [f for f in res.diff_findings if f.finding_type == "BRAND_SWITCH_EQUIVALENCE"]
    assert len(bsw) == 1
    assert set(bsw[0].involved_salts) == {"telmisartan", "amlodipine"}


def test_regression_non_mass_iu_display_strength_comparison() -> None:
    """Regression (Gate 2 BUG-01): 60000 IU vs 1000 IU must NOT be treated as equal strength."""
    from nijoush_diff_engine import SaltComponent, _salts_equal_strength

    s_60k = SaltComponent("Vitamin D3", "vitamin d3", "OTHER", None, "IU", "60000 IU")
    s_1k = SaltComponent("Vitamin D3", "vitamin d3", "OTHER", None, "IU", "1000 IU")
    assert _salts_equal_strength(s_60k, s_1k) is False


def test_regression_parse_percentage_composition() -> None:
    """Regression (Gate 2 BUG-02): COMP_PATTERN must parse percentage units like 'Hydrocortisone (1%)'."""
    import sys

    scripts_dir = Path(__file__).resolve().parents[1] / "data" / "scripts"
    if str(scripts_dir) not in sys.path:
        sys.path.insert(0, str(scripts_dir))
    import build_drug_db as bdb

    s_pct = bdb.parse_short_composition("Hydrocortisone (1%)")
    assert s_pct is not None
    assert s_pct["canonical_salt"] == "hydrocortisone"
    assert s_pct["unit"] == "%"
    assert s_pct["strength_mg"] is None
    assert s_pct["display_strength"] == "1%"


def test_regression_empty_allergy_string_must_not_trigger_conflict(engine: MolecularDiffEngine) -> None:
    """Regression (Gate 2 BUG-03): Blank allergy entry '' must never match 'penicillin'."""
    req = ReconciliationRequest(
        PatientContext("Bed-Blank-Allergy", 40, "M", [""], [""], 90.0),
        [CapturedMedItem("D1", "DISCHARGE", "Augmentin 625", "Augmentin 625", "1 tab", 2.0, 0.95)],
    )
    res = engine.reconcile(req)
    assert not any(f.finding_type == "ALLERGY_CONFLICT" for f in res.diff_findings)
