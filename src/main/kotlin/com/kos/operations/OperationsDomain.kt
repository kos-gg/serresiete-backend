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
    val uncheckedEntities: List<EntityResponse> = emptyList()
)
