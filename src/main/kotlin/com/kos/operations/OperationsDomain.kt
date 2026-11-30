package com.kos.operations

import com.kos.entities.domain.EntityResponse
import kotlinx.serialization.Serializable

enum class OperationStatusType { PENDING, COMPLETED, FAILED }

@Serializable
data class OperationStatus(
    val id: String,
    val status: OperationStatusType,
    val resourceId: String? = null,
    val error: String? = null,
    // Characters a completed view operation left out because they couldn't be checked.
    val uncheckedEntities: List<EntityResponse> = emptyList()
)
