from __future__ import annotations

import base64
import hashlib
import logging
import sqlite3
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

import main as backend_main

client = TestClient(backend_main.app)


@pytest.fixture(autouse=True)
def _clean_gcp_env(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("GCP_PROJECT_ID", raising=False)
    monkeypatch.delenv("ENABLE_CLOUD_TTS", raising=False)
    monkeypatch.delenv("VERTEX_MODEL_ID", raising=False)
    monkeypatch.delenv("VERTEX_FAST_MODEL_ID", raising=False)
    monkeypatch.delenv("DRUG_DB_PATH", raising=False)


def test_healthz_endpoint() -> None:
    resp = client.get("/healthz")
    assert resp.status_code == 200
    data = resp.json()
    assert data["status"] == "ok"
    assert data["service"] == "nijoush-backend"
    assert data["zero_phi_guard"] is True
    assert data["cloud_vertex_configured"] is False
    assert data["cloud_tts_configured"] is False


def test_handwriting_boost_local_stub_success(caplog: pytest.LogCaptureFixture) -> None:
    caplog.set_level(logging.INFO)
    fake_img_b64 = base64.b64encode(b"FAKE_PNG_BYTES_REDACTED_LINE").decode("ascii")
    payload = {
        "request_id": "req-001",
        "cropped_line_image_b64": fake_img_b64,
        "ocr_hint": "Telma AM 40",
        "ocr_confidence": 0.78,
        "pii_redacted": True,
    }
    resp = client.post("/v1/handwriting-boost", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["request_id"] == "req-001"
    assert body["candidate_drug_text"] == "Telma AM 40"
    assert body["confidence"] >= 0.90
    assert body["provider"] == "local_stub"
    assert body["model_id"] == "gemini-3.5-flash-lite"
    assert body["zero_phi_verified"] is True

    # Ensure raw image bytes / b64 / hint are never logged
    combined_logs = "\n".join(rec.getMessage() for rec in caplog.records)
    assert fake_img_b64 not in combined_logs
    assert "Telma AM 40" not in combined_logs


def test_handwriting_boost_rejects_unredacted_phi() -> None:
    payload = {
        "request_id": "req-002",
        "cropped_line_image_b64": base64.b64encode(b"line").decode("ascii"),
        "ocr_hint": "Augmentin 625",
        "ocr_confidence": 0.72,
        "pii_redacted": False,
    }
    resp = client.post("/v1/handwriting-boost", json=payload)
    assert resp.status_code == 400
    assert "Zero-PHI policy violation" in resp.json()["detail"]


@pytest.mark.parametrize(
    "pii_hint",
    [
        "Ramesh 9876543210 Telma-AM",
        "Call +91 98765 43210 for refill",
        "ID 1234 5678 9012 Glycomet-GP2",
        "Aadhaar 1234-5678-9012 Ecosprin 75",
        "Ref 123456789012 Pan-D",
    ],
)
def test_handwriting_boost_rejects_pii_in_ocr_hint(pii_hint: str) -> None:
    payload = {
        "request_id": "req-pii",
        "cropped_line_image_b64": base64.b64encode(b"line").decode("ascii"),
        "ocr_hint": pii_hint,
        "ocr_confidence": 0.81,
        "pii_redacted": True,
    }
    resp = client.post("/v1/handwriting-boost", json=payload)
    assert resp.status_code == 400
    assert "Zero-PHI policy violation" in resp.json()["detail"]


def test_handwriting_boost_rejects_empty_image() -> None:
    payload = {
        "request_id": "req-empty-img",
        "cropped_line_image_b64": "   ",
        "ocr_hint": "Tazloc-40",
        "ocr_confidence": 0.80,
        "pii_redacted": True,
    }
    resp = client.post("/v1/handwriting-boost", json=payload)
    assert resp.status_code in (400, 422)


def test_handwriting_boost_vertex_configured_hook(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GCP_PROJECT_ID", "nijoush-demo-proj")
    monkeypatch.setenv("VERTEX_MODEL_ID", "gemini-3.8-flash")

    captured: dict[str, str] = {}

    def fake_vertex_call(**kwargs: object) -> tuple[str, float]:
        captured["model_id"] = str(kwargs["model_id"])
        return "Tazloc-40 (Telmisartan 40 mg)", 0.96

    monkeypatch.setattr(backend_main, "_invoke_vertex_handwriting_boost", fake_vertex_call)

    payload = {
        "request_id": "req-vertex-01",
        "cropped_line_image_b64": base64.b64encode(b"cropped-line").decode("ascii"),
        "ocr_hint": "Tazl0 4O",
        "ocr_confidence": 0.55,
        "pii_redacted": True,
    }
    resp = client.post("/v1/handwriting-boost", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["provider"] == "vertex_ai"
    assert body["model_id"] == "gemini-3.8-flash"
    assert captured["model_id"] == "gemini-3.8-flash"
    assert body["candidate_drug_text"] == "Tazloc-40 (Telmisartan 40 mg)"
    assert body["zero_phi_verified"] is True


@pytest.mark.parametrize("lang", ["hi-IN", "te-IN", "kn-IN", "ta-IN", "en-IN"])
def test_patient_audio_fallback_all_supported_languages(lang: str) -> None:
    payload = {
        "text": "Take Ecosprin 75 mg once daily after breakfast.",
        "language_code": lang,
        "speaking_rate": 0.95,
    }
    resp = client.post("/v1/patient-audio", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["language_code"] == lang
    assert body["audio_b64"] is None
    assert body["mime_type"] == "audio/mp3"
    assert body["provider"] == "fallback_android_tts"
    assert body["fallback_required"] is True


def test_patient_audio_rejects_unsupported_language() -> None:
    payload = {
        "text": "Take medicine after meals.",
        "language_code": "fr-FR",
        "speaking_rate": 0.95,
    }
    resp = client.post("/v1/patient-audio", json=payload)
    assert resp.status_code == 422


def test_patient_audio_rejects_empty_and_overlong_text() -> None:
    empty_resp = client.post(
        "/v1/patient-audio",
        json={"text": "   ", "language_code": "en-IN"},
    )
    assert empty_resp.status_code in (400, 422)

    overlong_resp = client.post(
        "/v1/patient-audio",
        json={"text": "A" * 1501, "language_code": "en-IN"},
    )
    assert overlong_resp.status_code == 422


@pytest.mark.parametrize(
    "pii_text",
    [
        "Call nurse at +91-9876543210 for your Telma-AM refill.",
        "Patient mobile 87654 32109 should stop Pan-D.",
        "Aadhaar 4321 8765 1234 linked to discharge summary.",
    ],
)
def test_patient_audio_rejects_pii(pii_text: str) -> None:
    resp = client.post(
        "/v1/patient-audio",
        json={"text": pii_text, "language_code": "en-IN"},
    )
    assert resp.status_code == 400
    assert "Zero-PHI policy violation" in resp.json()["detail"]


def test_patient_audio_cloud_tts_hook(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GCP_PROJECT_ID", "nijoush-demo-proj")
    monkeypatch.setenv("ENABLE_CLOUD_TTS", "true")

    fake_mp3_b64 = base64.b64encode(b"ID3_FAKE_MP3").decode("ascii")
    monkeypatch.setattr(backend_main, "_invoke_cloud_tts", lambda **_: fake_mp3_b64)

    resp = client.post(
        "/v1/patient-audio",
        json={"text": "Stop old Telma-AM brand today.", "language_code": "hi-IN"},
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["provider"] == "gcp_cloud_tts"
    assert body["fallback_required"] is False
    assert body["audio_b64"] == fake_mp3_b64


def test_drug_db_version_standalone_defaults(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    missing_db = tmp_path / "nonexistent_demo_subset.db"
    monkeypatch.setenv("DRUG_DB_PATH", str(missing_db))
    monkeypatch.setenv("DEFAULT_DB_VERSION", "2026.12.15-standalone")
    monkeypatch.setenv("DEFAULT_DRUG_COUNT", "42")

    resp = client.get("/v1/drug-db/version")
    assert resp.status_code == 200
    body = resp.json()
    assert body["db_version"] == "2026.12.15-standalone"
    assert body["schema_version"] == "1.0.0"
    assert body["drug_count"] == 42
    assert body["sha256"] is None


def test_drug_db_version_reads_sqlite_metadata_and_sha256(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    db_file = tmp_path / "demo_subset.db"
    conn = sqlite3.connect(db_file)
    try:
        conn.execute("CREATE TABLE db_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        conn.executemany(
            "INSERT INTO db_metadata (key, value) VALUES (?, ?)",
            [
                ("schema_version", "1.0.0"),
                ("db_version", "2026.12.15-curated"),
                ("built_at_utc", "2026-12-15T13:40:00Z"),
                ("drug_count", "158"),
                ("triple_fdc_count", "36"),
                ("banned_fdc_count", "18"),
            ],
        )
        conn.commit()
    finally:
        conn.close()

    expected_sha = hashlib.sha256(db_file.read_bytes()).hexdigest()
    monkeypatch.setenv("DRUG_DB_PATH", str(db_file))

    resp = client.get("/v1/drug-db/version")
    assert resp.status_code == 200
    body = resp.json()
    assert body == {
        "db_version": "2026.12.15-curated",
        "schema_version": "1.0.0",
        "drug_count": 158,
        "triple_fdc_count": 36,
        "banned_fdc_count": 18,
        "updated_at_utc": "2026-12-15T13:40:00Z",
        "sha256": expected_sha,
    }


def test_drug_db_version_matches_actual_curated_demo_db() -> None:
    """Gate 2 probe: GET /v1/drug-db/version matches actual data/curated/demo_subset.db SHA-256 and counts."""
    db_path = Path(__file__).resolve().parent.parent / "data" / "curated" / "demo_subset.db"
    expected_sha = hashlib.sha256(db_path.read_bytes()).hexdigest()
    conn = sqlite3.connect(db_path)
    try:
        drug_count = conn.execute("SELECT COUNT(*) FROM drugs").fetchone()[0]
        triple_count = conn.execute("SELECT COUNT(*) FROM drugs WHERE salt_count >= 3").fetchone()[0]
        banned_count = conn.execute("SELECT COUNT(*) FROM banned_fdcs").fetchone()[0]
    finally:
        conn.close()

    resp = client.get("/v1/drug-db/version")
    assert resp.status_code == 200
    body = resp.json()
    assert body["sha256"] == expected_sha
    assert body["drug_count"] == drug_count
    assert body["triple_fdc_count"] == triple_count
    assert body["banned_fdc_count"] == banned_count


def test_regression_handwriting_boost_rejects_malformed_base64_in_local_mode() -> None:
    """Regression (Gate 2 BUG-05): Malformed base64 must be rejected even when GCP_PROJECT_ID is unset."""
    resp = client.post(
        "/v1/handwriting-boost",
        json={
            "request_id": "req-bad-b64",
            "cropped_line_image_b64": "NOT_VALID_BASE64!!!@@@",
            "ocr_hint": "Telma-AM",
            "ocr_confidence": 0.75,
            "pii_redacted": True,
        },
    )
    assert resp.status_code in (400, 422)


@pytest.mark.parametrize(
    "obfuscated_pii",
    [
        "+91 987 654 3210",
        "1234  5678  9012",
    ],
)
def test_regression_rejects_grouped_phone_and_double_spaced_aadhaar(obfuscated_pii: str) -> None:
    """Regression (Gate 2 BUG-06): Grouped 3-3-4 Indian phone and double-spaced Aadhaar must trigger Zero-PHI 400."""
    resp_boost = client.post(
        "/v1/handwriting-boost",
        json={
            "request_id": "req-obf-pii",
            "cropped_line_image_b64": base64.b64encode(b"line").decode("ascii"),
            "ocr_hint": obfuscated_pii,
            "ocr_confidence": 0.75,
            "pii_redacted": True,
        },
    )
    assert resp_boost.status_code == 400

    resp_audio = client.post(
        "/v1/patient-audio",
        json={"text": f"Ref {obfuscated_pii}", "language_code": "en-IN"},
    )
    assert resp_audio.status_code == 400
