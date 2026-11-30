package com.kos.eventsourcing.events

import com.kos.common.OffsetDateTimeSerializer
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
data class SkippedEvent(
    val version: Long,
    val operationId: String,
    val aggregateRoot: String,
    val owner: String,
    val eventType: String,
    val data: String,
    val reason: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val skippedAt: OffsetDateTime
)
