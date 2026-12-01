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
    private val lease: Lease,
    private val process: suspend (EventWithVersion) -> EventProcessOutcome,
) : WithLogger("event-subscription-$subscriptionName") {

    init {
        logger.info("started subscription")
    }

    suspend fun processPendingEvents(): Unit {
        if (!lease.acquireOrRenew()) return

        val initialState: SubscriptionState =
            subscriptionsRepository.getState(subscriptionName)
                ?: throw Exception("Not found subscription $subscriptionName")

        var version = initialState.version
        var lastError = initialState.lastError
        do {
            val batch = eventStore.getEvents(version, BATCH_SIZE).toList()
            for (event in batch) {
                if (!lease.acquireOrRenew()) return
                lastError = processEvent(event, lastError) ?: lastError
                version = event.version
            }
            val caughtUp = batch.size < BATCH_SIZE
        } while (!caughtUp)

        subscriptionsRepository.setState(
            subscriptionName,
            SubscriptionState(SubscriptionStatus.WAITING, version, OffsetDateTime.now(), lastError)
        )
    }

    suspend fun release() = lease.release()

    private suspend fun processEvent(event: EventWithVersion, lastError: String?): String? {
        val processed = catch({ Result.success(process(event)) }) { Result.failure(it) }

        // A shutdown from here on would lose the outcome and the event would be processed again on restart.
        return withContext(NonCancellable) {
            val error: String? = processed.fold(
                { outcome -> catch({ handle(event, outcome); null }) { saveFailedEvent(event, it) } },
                { saveFailedEvent(event, it) }
            )
            subscriptionsRepository.setState(
                subscriptionName,
                SubscriptionState(SubscriptionStatus.RUNNING, event.version, OffsetDateTime.now(), error ?: lastError)
            )
            error
        }
    }

    private suspend fun handle(event: EventWithVersion, outcome: EventProcessOutcome) {
        if (outcome is EventProcessOutcome.Processed) outcome.emitted?.let {
            eventStore.save(Event(event.event.aggregateRoot, event.event.operationId, it, event.event.owner, event.version))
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
