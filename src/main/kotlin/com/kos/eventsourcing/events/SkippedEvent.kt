package com.kos.eventsourcing.events

import com.kos.common.OffsetDateTimeSerializer
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

// An event the subscriptions skipped because it could not be read. `data` is the payload as it was stored.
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
