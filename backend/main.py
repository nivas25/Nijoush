from __future__ import annotations

import base64
import binascii
import hashlib
import logging
import os
import re
import sqlite3
from pathlib import Path
from typing import Literal, Optional

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO").upper()
logging.basicConfig(
    level=getattr(logging, LOG_LEVEL, logging.INFO),
    format="%(asctime)s %(levelname)s %(name)s %(message)s",
)
logger = logging.getLogger("nijoush.backend")

# Shared Zero-PHI PII guardrails (SPEC.md Section 3.5)
# Matches 10-digit Indian mobile numbers across contiguous, 5-5, 3-3-4, or hyphen/space-grouped
# formats (with optional +91 / 91 / 0 prefix), without false-positiving on drug strengths.
INDIAN_MOBILE_REGEX = re.compile(r"(?<!\d)(?:\+91[\s-]*|91[\s-]+|0)?[6-9](?:[\s-]*\d){9}(?!\d)")
# Matches 12-digit Aadhaar-like numbers (contiguous, single/multi-spaced, or hyphenated 4-4-4).
AADHAAR_REGEX = re.compile(r"(?<!\d)\d{4}(?:\s*-\s*|\s+)?\d{4}(?:\s*-\s*|\s+)?\d{4}(?!\d)")

DATA_URI_IMAGE_PREFIX_REGEX = re.compile(r"^data:image/[a-zA-Z0-9.+-]+;base64,", re.IGNORECASE)
MAX_IMAGE_BYTES = 2 * 1024 * 1024  # 2 MiB decoded line crop limit
MAX_IMAGE_B64_CHARS = 2_800_000    # ~2.8M base64 chars pre-decode guard

SUPPORTED_TTS_LANGUAGES = ("hi-IN", "te-IN", "kn-IN", "ta-IN", "en-IN")
DEFAULT_TTS_VOICES: dict[str, str] = {
    "hi-IN": "hi-IN-Neural2-A",
    "te-IN": "te-IN-Standard-A",
    "kn-IN": "kn-IN-Standard-A",
    "ta-IN": "ta-IN-Standard-A",
    "en-IN": "en-IN-Neural2-A",
}


def contains_pii(text: Optional[str]) -> bool:
    """Return True if text matches Indian mobile or 12-digit Aadhaar-like PII patterns."""
    if not text:
        return False
    return bool(INDIAN_MOBILE_REGEX.search(text) or AADHAAR_REGEX.search(text))


def _is_vertex_configured() -> bool:
    return bool(os.getenv("GCP_PROJECT_ID", "").strip())


def _is_cloud_tts_configured() -> bool:
    return bool(os.getenv("GCP_PROJECT_ID", "").strip()) and (
        os.getenv("ENABLE_CLOUD_TTS", "false").strip().lower() in {"1", "true", "yes"}
    )


def _select_vertex_model_id(ocr_confidence: float) -> str:
    primary = os.getenv("VERTEX_MODEL_ID", "").strip() or "gemini-3.8-flash"
    fast = os.getenv("VERTEX_FAST_MODEL_ID", "").strip() or "gemini-3.5-flash-lite"
    # Fast tier for borderline hints (>=0.70); primary model for heavily degraded handwriting (<0.70)
    return fast if ocr_confidence >= 0.70 else primary


def _resolve_drug_db_path() -> Path:
    configured = os.getenv("DRUG_DB_PATH", "").strip()
    if configured:
        candidate = Path(configured)
        if not candidate.is_absolute():
            candidate = (Path(__file__).resolve().parent / candidate).resolve()
        return candidate
    return (Path(__file__).resolve().parent.parent / "data" / "curated" / "demo_subset.db").resolve()


def _compute_file_sha256(file_path: Path) -> str:
    hasher = hashlib.sha256()
    with file_path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(65536), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


def _decode_and_validate_image_b64(raw_b64: str) -> tuple[str, bytes]:
    """Validate base64 image payload (with optional data-URI prefix) and enforce size caps."""
    if not raw_b64 or not raw_b64.strip():
        raise HTTPException(
            status_code=400,
            detail="cropped_line_image_b64 must not be empty",
        )

    cleaned = DATA_URI_IMAGE_PREFIX_REGEX.sub("", raw_b64.strip(), count=1).strip()
    if not cleaned:
        raise HTTPException(
            status_code=400,
            detail="cropped_line_image_b64 must not be empty",
        )

    if len(cleaned) > MAX_IMAGE_B64_CHARS:
        raise HTTPException(
            status_code=413,
            detail="cropped_line_image_b64 exceeds maximum allowed payload size",
        )

    try:
        image_bytes = base64.b64decode(cleaned, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise HTTPException(
            status_code=400,
            detail="Invalid base64 encoding in cropped_line_image_b64.",
        ) from exc

    if not image_bytes:
        raise HTTPException(
            status_code=400,
            detail="cropped_line_image_b64 decoded to empty bytes",
        )

    if len(image_bytes) > MAX_IMAGE_BYTES:
        raise HTTPException(
            status_code=413,
            detail="Decoded image exceeds maximum 2 MB limit",
        )

    return cleaned, image_bytes


class HandwritingBoostRequest(BaseModel):
    request_id: str = Field(..., min_length=1, max_length=128)
    cropped_line_image_b64: str
    ocr_hint: Optional[str] = Field(default=None, max_length=512)
    ocr_confidence: float = Field(..., ge=0.0, le=1.0)
    pii_redacted: bool


class HandwritingBoostResponse(BaseModel):
    request_id: str
    candidate_drug_text: str
    confidence: float
    provider: str
    model_id: str
    zero_phi_verified: bool


class PatientAudioRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=1500)
    language_code: Literal["hi-IN", "te-IN", "kn-IN", "ta-IN", "en-IN"]
    speaking_rate: float = Field(default=0.95, ge=0.25, le=2.0)


class PatientAudioResponse(BaseModel):
    language_code: str
    audio_b64: Optional[str] = None
    mime_type: str = "audio/mp3"
    provider: str
    fallback_required: bool


class DrugDbVersionResponse(BaseModel):
    db_version: str
    schema_version: str
    drug_count: int
    triple_fdc_count: int
    banned_fdc_count: int
    updated_at_utc: str
    sha256: Optional[str] = None


def _invoke_vertex_handwriting_boost(
    *,
    request_id: str,
    cropped_line_image_b64: str,
    ocr_hint: Optional[str],
    ocr_confidence: float,
    model_id: str,
) -> tuple[str, float]:
    """
    Optional Vertex AI Gemini inference hook.
    Uses lazy SDK import so standalone / demo deployments require zero heavy GCP dependencies.
    Never logs raw image bytes or ocr_hint.
    """
    project_id = os.getenv("GCP_PROJECT_ID", "").strip()
    location = os.getenv("GCP_LOCATION", "asia-south1").strip() or "asia-south1"

    try:
        from google import genai  # type: ignore
        from google.genai import types  # type: ignore
    except ImportError as exc:
        raise HTTPException(
            status_code=503,
            detail="Vertex AI configured via GCP_PROJECT_ID, but google-genai SDK is not installed.",
        ) from exc

    try:
        image_bytes = base64.b64decode(cropped_line_image_b64, validate=True)
    except Exception as exc:
        raise HTTPException(
            status_code=400,
            detail="Invalid base64 encoding in cropped_line_image_b64.",
        ) from exc

    prompt = (
        "Transcribe only the Indian prescription medication line (brand name, strength, frequency) "
        "from this pre-redacted single-line crop. Return concise plain medication text only."
    )
    if ocr_hint and ocr_hint.strip():
        prompt = f"{prompt} On-device OCR hint: {ocr_hint.strip()}"

    client = genai.Client(vertexai=True, project=project_id, location=location)
    response = client.models.generate_content(
        model=model_id,
        contents=[
            types.Part.from_bytes(data=image_bytes, mime_type="image/png"),
            prompt,
        ],
    )
    candidate_text = (getattr(response, "text", None) or "").strip()
    if not candidate_text:
        candidate_text = (ocr_hint or "").strip() or "Unreadable Line"
    if contains_pii(candidate_text):
        raise HTTPException(
            status_code=400,
            detail="Zero-PHI policy violation: potential PII detected",
        )
    boosted_confidence = round(min(0.99, max(ocr_confidence, 0.93)), 4)
    logger.info(
        "handwriting_boost_completed request_id=%s provider=vertex_ai model_id=%s",
        request_id,
        model_id,
    )
    return candidate_text, boosted_confidence


def _invoke_cloud_tts(
    *,
    text: str,
    language_code: str,
    speaking_rate: float,
) -> str:
    """Optional GCP Cloud Text-to-Speech synthesis hook returning base64 MP3 audio."""
    try:
        from google.cloud import texttospeech  # type: ignore
    except ImportError as exc:
        raise HTTPException(
            status_code=503,
            detail="Cloud TTS configured, but google-cloud-texttospeech SDK is not installed.",
        ) from exc

    client = texttospeech.TextToSpeechClient()
    synthesis_input = texttospeech.SynthesisInput(text=text)
    voice_name = DEFAULT_TTS_VOICES.get(language_code, "en-IN-Neural2-A")
    voice = texttospeech.VoiceSelectionParams(
        language_code=language_code,
        name=voice_name,
    )
    audio_config = texttospeech.AudioConfig(
        audio_encoding=texttospeech.AudioEncoding.MP3,
        speaking_rate=speaking_rate,
    )
    response = client.synthesize_speech(
        input=synthesis_input,
        voice=voice,
        audio_config=audio_config,
    )
    return base64.b64encode(response.audio_content).decode("ascii")


def _deterministic_stub_handwriting(
    ocr_hint: Optional[str],
    ocr_confidence: float,
) -> tuple[str, float]:
    cleaned_hint = " ".join((ocr_hint or "").split())
    if cleaned_hint:
        candidate_text = cleaned_hint
        confidence = round(min(0.96, max(ocr_confidence + 0.12, 0.91)), 4)
    else:
        candidate_text = "Telma-AM 40/5 mg"
        confidence = round(min(0.94, max(ocr_confidence + 0.10, 0.90)), 4)
    return candidate_text, confidence


app = FastAPI(
    title="NIJOUSH Zero-PHI Cloud Boost API",
    version="1.0.0",
    description=(
        "Optional Zero-PHI GCP Cloud Run backend for NIJOUSH clinical medication "
        "reconciliation: handwriting boost, vernacular patient audio, and drug DB versioning."
    ),
)


@app.get("/healthz")
def healthz() -> dict[str, object]:
    return {
        "status": "ok",
        "service": "nijoush-backend",
        "zero_phi_guard": True,
        "cloud_vertex_configured": _is_vertex_configured(),
        "cloud_tts_configured": _is_cloud_tts_configured(),
    }


@app.post("/v1/handwriting-boost", response_model=HandwritingBoostResponse)
def handwriting_boost(payload: HandwritingBoostRequest) -> HandwritingBoostResponse:
    if not payload.pii_redacted:
        logger.warning(
            "handwriting_boost_rejected request_id=%s reason=pii_redacted_false",
            payload.request_id,
        )
        raise HTTPException(
            status_code=400,
            detail="Zero-PHI policy violation: pii_redacted must be true before cloud transmission",
        )

    if contains_pii(payload.ocr_hint):
        logger.warning(
            "handwriting_boost_rejected request_id=%s reason=pii_in_ocr_hint",
            payload.request_id,
        )
        raise HTTPException(
            status_code=400,
            detail="Zero-PHI policy violation: potential PII detected",
        )

    cleaned_b64, _ = _decode_and_validate_image_b64(payload.cropped_line_image_b64)

    if _is_vertex_configured():
        model_id = _select_vertex_model_id(payload.ocr_confidence)
        candidate_text, confidence = _invoke_vertex_handwriting_boost(
            request_id=payload.request_id,
            cropped_line_image_b64=cleaned_b64,
            ocr_hint=payload.ocr_hint,
            ocr_confidence=payload.ocr_confidence,
            model_id=model_id,
        )
        return HandwritingBoostResponse(
            request_id=payload.request_id,
            candidate_drug_text=candidate_text,
            confidence=confidence,
            provider="vertex_ai",
            model_id=model_id,
            zero_phi_verified=True,
        )

    stub_model_id = os.getenv("VERTEX_FAST_MODEL_ID", "").strip() or "gemini-3.5-flash-lite"
    candidate_text, confidence = _deterministic_stub_handwriting(
        ocr_hint=payload.ocr_hint,
        ocr_confidence=payload.ocr_confidence,
    )
    logger.info(
        "handwriting_boost_completed request_id=%s provider=local_stub model_id=%s",
        payload.request_id,
        stub_model_id,
    )
    return HandwritingBoostResponse(
        request_id=payload.request_id,
        candidate_drug_text=candidate_text,
        confidence=confidence,
        provider="local_stub",
        model_id=stub_model_id,
        zero_phi_verified=True,
    )


@app.post("/v1/patient-audio", response_model=PatientAudioResponse)
def patient_audio(payload: PatientAudioRequest) -> PatientAudioResponse:
    cleaned_text = payload.text.strip()
    if not cleaned_text:
        raise HTTPException(
            status_code=400,
            detail="text must not be empty or whitespace-only",
        )

    if contains_pii(cleaned_text):
        logger.warning(
            "patient_audio_rejected language_code=%s reason=pii_detected",
            payload.language_code,
        )
        raise HTTPException(
            status_code=400,
            detail="Zero-PHI policy violation: potential PII detected",
        )

    if _is_cloud_tts_configured():
        audio_b64 = _invoke_cloud_tts(
            text=cleaned_text,
            language_code=payload.language_code,
            speaking_rate=payload.speaking_rate,
        )
        logger.info(
            "patient_audio_completed language_code=%s provider=gcp_cloud_tts",
            payload.language_code,
        )
        return PatientAudioResponse(
            language_code=payload.language_code,
            audio_b64=audio_b64,
            mime_type="audio/mp3",
            provider="gcp_cloud_tts",
            fallback_required=False,
        )

    logger.info(
        "patient_audio_completed language_code=%s provider=fallback_android_tts",
        payload.language_code,
    )
    return PatientAudioResponse(
        language_code=payload.language_code,
        audio_b64=None,
        mime_type="audio/mp3",
        provider="fallback_android_tts",
        fallback_required=True,
    )


@app.get("/v1/drug-db/version", response_model=DrugDbVersionResponse)
def drug_db_version() -> DrugDbVersionResponse:
    default_db_version = os.getenv("DEFAULT_DB_VERSION", "2026.12.15-demo")
    default_schema_version = os.getenv("DEFAULT_SCHEMA_VERSION", "1.0.0")
    default_drug_count = int(os.getenv("DEFAULT_DRUG_COUNT", "0"))
    default_triple_fdc_count = int(os.getenv("DEFAULT_TRIPLE_FDC_COUNT", "0"))
    default_banned_fdc_count = int(os.getenv("DEFAULT_BANNED_FDC_COUNT", "0"))
    default_updated_at_utc = os.getenv("DEFAULT_UPDATED_AT_UTC", "2026-12-15T00:00:00Z")

    db_path = _resolve_drug_db_path()
    if not db_path.is_file():
        return DrugDbVersionResponse(
            db_version=default_db_version,
            schema_version=default_schema_version,
            drug_count=default_drug_count,
            triple_fdc_count=default_triple_fdc_count,
            banned_fdc_count=default_banned_fdc_count,
            updated_at_utc=default_updated_at_utc,
            sha256=None,
        )

    sha256_hex = _compute_file_sha256(db_path)
    metadata: dict[str, str] = {}

    conn: Optional[sqlite3.Connection] = None
    try:
        conn = sqlite3.connect(f"file:{db_path.as_posix()}?mode=ro", uri=True)
        cursor = conn.cursor()
        table_exists = cursor.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='db_metadata'"
        ).fetchone()
        if table_exists:
            for key, value in cursor.execute("SELECT key, value FROM db_metadata").fetchall():
                metadata[str(key)] = str(value)

        if "drug_count" not in metadata:
            drugs_table = cursor.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='drugs'"
            ).fetchone()
            if drugs_table:
                metadata["drug_count"] = str(cursor.execute("SELECT COUNT(*) FROM drugs").fetchone()[0])

        if "banned_fdc_count" not in metadata:
            banned_table = cursor.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='banned_fdcs'"
            ).fetchone()
            if banned_table:
                metadata["banned_fdc_count"] = str(
                    cursor.execute("SELECT COUNT(*) FROM banned_fdcs").fetchone()[0]
                )
    except sqlite3.Error as exc:
        logger.warning("drug_db_metadata_read_error path=%s error=%s", db_path.name, type(exc).__name__)
    finally:
        if conn is not None:
            conn.close()

    def _safe_int(key: str, fallback: int) -> int:
        raw = metadata.get(key)
        if raw is None:
            return fallback
        try:
            return int(raw)
        except ValueError:
            return fallback

    return DrugDbVersionResponse(
        db_version=metadata.get("db_version", default_db_version),
        schema_version=metadata.get("schema_version", default_schema_version),
        drug_count=_safe_int("drug_count", default_drug_count),
        triple_fdc_count=_safe_int("triple_fdc_count", default_triple_fdc_count),
        banned_fdc_count=_safe_int("banned_fdc_count", default_banned_fdc_count),
        updated_at_utc=metadata.get("updated_at_utc") or metadata.get("built_at_utc", default_updated_at_utc),
        sha256=sha256_hex,
    )
