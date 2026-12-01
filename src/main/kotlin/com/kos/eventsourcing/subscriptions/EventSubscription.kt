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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.OffsetDateTime
import java.util.concurrent.TimeoutException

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

class ExpectedFailure(message: String) : RuntimeException(message)

class EventSubscription(
    val subscriptionName: String,
    private val eventStore: EventStore,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val lease: Lease,
    private val eventTimeout: Duration = EVENT_TIMEOUT,
    private val process: suspend (EventWithVersion) -> EventProcessOutcome,
) : WithLogger("event-subscription-$subscriptionName") {

    init {
        logger.info("started subscription")
    }

    suspend fun processPendingEvents(): Unit {
        if (lease.acquireOrRenew()) {
            val initialState: SubscriptionState =
                subscriptionsRepository.getState(subscriptionName)
                    ?: throw Exception("Not found subscription $subscriptionName")

            if (initialState.status != SubscriptionStatus.FAILED || claimRetry(initialState)) {
                processFrom(initialState.version)
            }
        }
    }

    suspend fun release() = lease.release()

    private suspend fun processFrom(lastProcessedVersion: Long) {
        var version: Long? = lastProcessedVersion
        var caughtUp = false
        while (version != null && !caughtUp) {
            val batch = eventStore.getEvents(version, BATCH_SIZE).toList()
            version = processBatch(batch, version)
            caughtUp = batch.size < BATCH_SIZE
        }

        version?.let {
            subscriptionsRepository.setState(
                subscriptionName,
                SubscriptionState(SubscriptionStatus.WAITING, it, OffsetDateTime.now())
            )
        }
    }

    // Null once the subscription stops, because it lost its lease or an event failed unexpectedly.
    private suspend fun processBatch(batch: List<EventWithVersion>, lastProcessedVersion: Long): Long? =
        batch.fold<EventWithVersion, Long?>(lastProcessedVersion) { version, event ->
            version?.takeIf { lease.acquireOrRenew() && processEvent(event, it) }?.let { event.version }
        }

    private suspend fun claimRetry(failed: SubscriptionState): Boolean {
        val now = OffsetDateTime.now()
        return !failed.time.plus(RETRY_EVERY).isAfter(now) &&
            subscriptionsRepository.compareAndSetState(
                subscriptionName,
                failed,
                failed.copy(status = SubscriptionStatus.RUNNING, time = now)
            )
    }

    private suspend fun processEvent(event: EventWithVersion, lastProcessedVersion: Long): Boolean {
        val processed = catch({ Result.success(processWithTimeout(event)) }) { Result.failure(it) }

        // A shutdown from here on would lose the outcome and the event would be processed again on restart.
        return withContext(NonCancellable) {
            val stopped = when (val failure = processed.mapCatching { handle(event, it) }.exceptionOrNull()) {
                null -> false
                is ExpectedFailure -> {
                    saveFailedEvent(event, failure)
                    false
                }

                else -> {
                    stopAt(lastProcessedVersion, event, failure)
                    true
                }
            }
            if (!stopped) {
                subscriptionsRepository.setState(
                    subscriptionName,
                    SubscriptionState(SubscriptionStatus.RUNNING, event.version, OffsetDateTime.now())
                )
            }
            !stopped
        }
    }

    private suspend fun processWithTimeout(event: EventWithVersion): EventProcessOutcome {
        var outcome: EventProcessOutcome? = null
        try {
            withTimeoutOrNull(eventTimeout.toMillis()) { outcome = process(event) }
        } catch (cancelled: CancellationException) {
            // Leaving withTimeoutOrNull after a shutdown throws even when the event was already processed.
            outcome ?: throw cancelled
        }
        return outcome ?: throw TimeoutException("Processing took longer than ${eventTimeout.toSeconds()} seconds")
    }

    private suspend fun handle(event: EventWithVersion, outcome: EventProcessOutcome) {
        if (outcome is EventProcessOutcome.Processed) outcome.emitted?.let {
            eventStore.save(Event(event.event.aggregateRoot, event.event.operationId, it, event.event.owner, event.version))
        }
        logger.info("Event v{} ({}) {}", event.version, event.event.eventData.eventType, outcome)
    }

    private suspend fun saveFailedEvent(event: EventWithVersion, failure: ExpectedFailure) {
        logger.warn("processing event ${event.version} has failed, skipping it: ${failure.message}")
        eventStore.saveFailedEvent(event, failure.stackTraceToString(), failure.message)
    }

    private suspend fun stopAt(lastProcessedVersion: Long, event: EventWithVersion, throwable: Throwable) {
        logger.error("processing event ${event.version} has failed, stopping until it is retried or skipped", throwable)
        subscriptionsRepository.setState(
            subscriptionName,
            SubscriptionState(
                SubscriptionStatus.FAILED,
                lastProcessedVersion,
                OffsetDateTime.now(),
                throwable.message ?: throwable.javaClass.simpleName
            )
        )
    }

    private companion object {
        const val BATCH_SIZE = 100
        val EVENT_TIMEOUT: Duration = Duration.ofMinutes(4)
        val RETRY_EVERY: Duration = Duration.ofMinutes(5)
    }
}
