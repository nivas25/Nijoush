package com.nijoush.app.domain.agent

import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SaltSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class DoctorTurnActionType {
    ADD_DRUG,
    REPLACE_DRUG,
    REMOVE_DRUG,
    SET_HOME_STATUS,
    UPDATE_DOSE,
    ASK_QUESTION,
    ASK_ALTERNATIVE,
    APPROVE_DRAFT,
    GREET_OR_IDENTITY,
    SUMMARIZE_PATIENT,
    OUT_OF_SCOPE,
}

@Serializable
data class StructuredDoctorAction(
    @SerialName("type") val type: DoctorTurnActionType,
    @SerialName("brand_query") val brandQuery: String? = null,
    @SerialName("target_brand") val targetBrand: String? = null,
    @SerialName("new_brand_query") val newBrandQuery: String? = null,
    @SerialName("home_status") val homeStatus: String? = null, // CONTINUE, HOLD, STOP
    @SerialName("frequency_code") val frequencyCode: String? = null, // MUST BE null unless spoken
    @SerialName("timing_instruction") val timingInstruction: String? = null, // MUST BE null unless spoken
    @SerialName("duration_days") val durationDays: Int? = null, // MUST BE null unless spoken
    @SerialName("question_topic") val questionTopic: String? = null,
    @SerialName("reason") val reason: String? = null,
)

@Serializable
data class StructuredDoctorTurn(
    @SerialName("transcript") val transcript: String = "",
    @SerialName("actions") val actions: List<StructuredDoctorAction> = emptyList(),
)

/**
 * Compact ~180-token Zero-PHI clinical state injected into every fresh LLM turn
 * (identical across Online Vertex AI and Offline Gemma 4 E2B), including salts & hazards
 * so offline voice understanding has full clinical context.
 */
data class CompactClinicalSnapshot(
    val anonymizedBlock: String,
    val patientDetails: PatientWithDetails?,
) {
    companion object {
        private val saltJson = Json { ignoreUnknownKeys = true }

        fun from(
            patientDetails: PatientWithDetails?,
            homeItems: List<MedicationItemEntity>,
            draftItems: List<DoctorOrderItem>,
        ): CompactClinicalSnapshot {
            val age = patientDetails?.patient?.ageYears?.toString() ?: "?"
            val sex = patientDetails?.patient?.sex ?: "?"
            val egfr = patientDetails?.patient?.egfrValue?.toInt()?.toString() ?: "normal"
            val liver = if (patientDetails?.patient?.hasLiverDisease == true) "Y" else "N"
            val preg = if (patientDetails?.patient?.isPregnant == true) "Y" else "N"
            val allergies = patientDetails?.allergies
                ?.joinToString(", ") { it.substanceOrClass }
                ?.take(80)
                ?.ifBlank { "None" } ?: "None"

            val homeSummary = if (homeItems.isEmpty()) {
                "None"
            } else {
                homeItems.joinToString("; ") { h ->
                    val salts = runCatching {
                        saltJson.decodeFromString<List<SaltSnapshot>>(h.saltsJson)
                    }.getOrDefault(emptyList())
                    val saltPart = if (salts.isNotEmpty()) {
                        " [${salts.joinToString("+") { "${it.saltName} ${it.displayStrength}" }}]"
                    } else ""
                    "${h.brandName}$saltPart ${h.frequencyCode} (${h.clinicalStatus.name})"
                }.take(320)
            }

            val draftSummary = if (draftItems.isEmpty()) {
                "None"
            } else {
                draftItems.joinToString("; ") { d ->
                    val sched = d.frequencyCode.ifBlank { "Unscheduled" }
                    "${d.brandName} $sched [${d.safetyStatus.name}]"
                }.take(240)
            }

            val raw = "PATIENT (Zero-PHI): ${age}y $sex | eGFR:$egfr | Liver:$liver | Preg:$preg | " +
                "Allergies:$allergies\nHOME MEDS: $homeSummary\nDRAFT ORDERS: $draftSummary"
            val scrubbed = GuardrailSupervisor.scrubPhi(raw, patientDetails)
            return CompactClinicalSnapshot(anonymizedBlock = scrubbed, patientDetails = patientDetails)
        }
    }
}

/**
 * Unified intent parser contract implemented identically by Online (Vertex AI) and Offline (Gemma 4 E2B).
 */
interface NijoushIntentModel {
    val engineMode: NijoushEngineMode
    suspend fun parseTurn(
        snapshot: CompactClinicalSnapshot,
        userText: String?,
        audioFile: File?,
    ): Result<StructuredDoctorTurn>
}

object NijoushSharedPrompts {
    val DOCTOR_TURN_SYSTEM_PROMPT = """
        You are Nijoush, a warm, sharp Indian hospital ward clinical partner helping doctors reconcile medications safely.
        Listen carefully to the doctor's voice/text (English, Hindi, Telugu, Kannada, Tamil, or code-mixed Indian English) and match spoken drug names accurately against standard Indian brands and the HOME MEDS / DRAFT ORDERS context.

        Reply ONLY with ONE valid JSON object (no markdown, no extra text):
        {"transcript":"exact spoken words","actions":[{"type":"ADD_DRUG","brand_query":"exact brand spoken","frequency_code":null,"timing_instruction":null,"duration_days":null}]}

        Valid "type" values:
        - "ADD_DRUG": doctor orders/adds a medicine -> set "brand_query", and ONLY if spoken set "frequency_code"/"timing_instruction"/"duration_days"
        - "REPLACE_DRUG": doctor swaps a drug -> set "target_brand" and "new_brand_query"
        - "REMOVE_DRUG": ONLY when doctor explicitly asks to remove/delete a specific named medicine -> set "target_brand"
        - "SET_HOME_STATUS": doctor says continue/hold/stop a specific named home medicine -> set "target_brand" and "home_status" ("CONTINUE"|"HOLD"|"STOP")
        - "UPDATE_DOSE": update schedule -> set "target_brand" (or null) + spoken schedule
        - "SUMMARIZE_PATIENT": doctor asks to summarize the patient, condition, or current medications
        - "GREET_OR_IDENTITY": doctor greets ("hi", "hello") or asks "who are you?" / "what can you do?"
        - "ASK_QUESTION": clinical question about a specific drug, allergy, kidney safety, or interaction -> set "question_topic"
        - "ASK_ALTERNATIVE": asks for safe alternatives -> set "target_brand"
        - "OUT_OF_SCOPE": off-topic question (weather, jokes, cricket, general trivia) OR profanity/abuse/nonsense -> NEVER emit ADD_DRUG or REMOVE_DRUG!
        - "APPROVE_DRAFT": asks to auto-approve

        CRITICAL RULES:
        1. Transcribe ONLY what the doctor actually said — NEVER invent example drugs!
        2. Normalize Indian shorthand ONLY when spoken: OD->"1-0-0", BD/BID->"1-0-1", TDS/TID->"1-1-1", HS->"0-0-1", SOS->"SOS".
        3. frequency_code, timing_instruction, and duration_days MUST BE null unless explicitly spoken. Never guess doses.
    """.trimIndent()
}
