package com.kos.eventsourcing.subscriptions

import arrow.core.raise.catch
import com.kos.common.OffsetDateTimeSerializer
import com.kos.common.WithLogger
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventData
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsRepository
import com.kos.leases.Lease
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

enum class SubscriptionStatus {
    WAITING,
    RUNNING,
    FAILED
}

sealed interface EventProcessOutcome {
    data class Processed(val emitted: EventData? = null) : EventProcessOutcome {
        override fun toString() = "processed" + emitted?.let { ", emitted ${it.eventType}" }.orEmpty()
    }

    data object Skipped : EventProcessOutcome {
        override fun toString() = "skipped"
    }
}

@Serializable
data class SubscriptionState(
    val status: SubscriptionStatus,
    val version: Long,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val time: OffsetDateTime,
    val lastError: String? = null
)

class EventSubscription(
    val subscriptionName: String,
    private val eventStore: EventStore,
    private val subscriptionsRepository: SubscriptionsRepository,
    // Only the instance holding it processes the subscription.
    private val lease: Lease,
    private val process: suspend (EventWithVersion) -> EventProcessOutcome,
) : WithLogger("event-subscription-$subscriptionName") {

    init {
        logger.info("started subscription")
    }

    suspend fun processPendingEvents(): Unit {
        if (!lease.acquire()) return

        val initialState: SubscriptionState =
            subscriptionsRepository.getState(subscriptionName)
                ?: throw Exception("Not found subscription $subscriptionName")

        var version = initialState.version
        var lastError = initialState.lastError
        do {
            val batch = eventStore.getEvents(version, BATCH_SIZE).toList()
            for (event in batch) {
                // Renewed on every event; if another instance took it over, stop and leave the rest to it.
                if (!lease.acquire()) return
                lastError = processEvent(event, lastError)
                version = event.version
            }
        // A short batch means it caught up; events emitted meanwhile are left for the next run.
        } while (batch.size == BATCH_SIZE)

        subscriptionsRepository.setState(
            subscriptionName,
            SubscriptionState(SubscriptionStatus.WAITING, version, OffsetDateTime.now(), lastError)
        )
    }

    // Lets another instance take the subscription over right away, e.g. on shutdown.
    suspend fun release() = lease.release()

    // Returns the subscription's last error after processing the event.
    private suspend fun processEvent(event: EventWithVersion, lastError: String?): String? {
        val processed = catch({ Result.success(process(event)) }) { Result.failure(it) }

        // Once processed, a shutdown must not drop the outcome or the checkpoint,
        // or the event would be processed again on the next start.
        return withContext(NonCancellable) {
            val error: String? = processed.fold(
                { outcome -> catch({ handle(event, outcome); null }) { saveFailedEvent(event, it) } },
                { saveFailedEvent(event, it) }
            )
            subscriptionsRepository.setState(
                subscriptionName,
                SubscriptionState(SubscriptionStatus.RUNNING, event.version, OffsetDateTime.now(), error ?: lastError)
            )
            error ?: lastError
        }
    }

    private suspend fun handle(event: EventWithVersion, outcome: EventProcessOutcome) {
        if (outcome is EventProcessOutcome.Processed) outcome.emitted?.let {
            eventStore.save(Event(event.event.aggregateRoot, event.event.operationId, it, event.event.owner))
        }
        logger.info("Event v{} ({}) {}", event.version, event.event.eventData.eventType, outcome)
    }

    private suspend fun saveFailedEvent(event: EventWithVersion, throwable: Throwable): String {
        logger.error("processing event ${event.version} has failed, skipping it", throwable)
        val message = throwable.message ?: throwable.javaClass.simpleName
        eventStore.saveFailedEvent(event, throwable.stackTraceToString(), message)
        return message
    }

    private companion object {
        const val BATCH_SIZE = 100
    }
}
