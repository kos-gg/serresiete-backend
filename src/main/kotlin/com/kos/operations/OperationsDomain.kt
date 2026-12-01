package com.kos.operations

import com.kos.common.OffsetDateTimeSerializer
import com.kos.entities.domain.EntityResponse
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

enum class OperationStatusType { PENDING, COMPLETED, FAILED }

@Serializable
data class OperationStatus(
    val id: String,
    val status: OperationStatusType,
    val resourceId: String? = null,
    val error: String? = null,
    val uncheckedEntities: List<EntityResponse> = emptyList()
)

@Serializable
data class OperationRecord(
    val id: String,
    val owner: String,
    val aggregateRoot: String,
    val type: String,
    val status: OperationStatusType,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val startedAt: OffsetDateTime,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastEventAt: OffsetDateTime,
    val eventCount: Int
)

@Serializable
data class OperationsMetadata(val totalCount: Int)

@Serializable
data class GetOperationsResponse(val metadata: OperationsMetadata? = null, val records: List<OperationRecord>)
