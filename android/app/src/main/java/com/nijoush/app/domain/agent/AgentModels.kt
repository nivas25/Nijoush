package com.nijoush.app.domain.agent

import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.HomeMedReviewItem
import com.nijoush.app.domain.model.DrugWithSalts

enum class NijoushAgentState {
    IDLE,
    LISTENING,
    PROCESSING,
    EXECUTING_TOOLS,
    SPEAKING,
    ERROR,
}

enum class NijoushEngineMode(val label: String) {
    OFFLINE_GEMMA_4_E2B("Offline · Gemma 4 E2B"),
    OFFLINE_RULE_ENGINE("Offline · Rule Engine"),
    ONLINE_VERTEX_AI("Online · Vertex AI"),
}

data class ToolCallTrace(
    val toolName: String,
    val argsSummary: String,
    val verdictSummary: String,
)

data class NijoushTurnResult(
    val transcript: String,
    val reply: String,
    val engineMode: NijoushEngineMode,
    val updatedDraft: List<DoctorOrderItem>,
    val updatedHomeDecisions: Map<String, HomeMedDecision>,
    val safeAlternatives: List<DoctorOrderItem> = emptyList(),
    val verificationCandidates: List<DrugWithSalts> = emptyList(),
    val toolTraces: List<ToolCallTrace> = emptyList(),
    val guardrailBlocked: Boolean = false,
)

data class NijoushSessionSnapshot(
    val baselineSummary: String?,
    val baselineReviews: List<HomeMedReviewItem>,
)
