package com.nijoush.app.domain.repository

import com.nijoush.app.domain.model.BannedFdcInfo
import com.nijoush.app.domain.model.DrugSearchResult
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.SafetyRuleRecord

interface DrugReferenceRepository {
    suspend fun searchBrandsFts(query: String, limit: Int = 20): List<DrugSearchResult>
    suspend fun searchBrandsWithSalts(query: String, limit: Int = 5): List<DrugWithSalts>
    suspend fun getDrugWithSalts(drugId: Long): DrugWithSalts?
    suspend fun resolveBrandBestMatch(brandQuery: String): DrugWithSalts?
    suspend fun checkCdscoBan(canonicalSalts: List<String>): BannedFdcInfo?
    suspend fun getTier1SafetyRules(): List<SafetyRuleRecord>
    suspend fun getMetadata(): Map<String, String>
}
