package com.kos.eventsourcing.subscriptions

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.common.OffsetDateTimeSerializer
import com.kos.common.WithLogger
import com.kos.common.error.ControllerError
import com.kos.common.error.NotFound
import com.kos.common.error.SubscriptionEventMismatch
import com.kos.common.error.SubscriptionNotFailed
import com.kos.eventsourcing.events.EventSummary
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsRepository
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
data class EventSubscriptionResponse(
    val status: SubscriptionStatus,
    val version: Long,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val time: OffsetDateTime,
    val lastError: String?,
    val pendingEvents: Int,
    val nextEvent: EventSummary?
)

@Serializable
data class SkipEventRequest(val version: Long)

class EventSubscriptionService(
    private val subscriptionsRepository: SubscriptionsRepository,
    private val eventStore: EventStore,
    private val newEvents: NewEventsSignal
) : WithLogger("eventSubscriptionService") {
    suspend fun getEventSubscriptions(): Map<String, EventSubscriptionResponse> =
        subscriptionsRepository.getEventSubscriptions().mapValues { (_, state) ->
            EventSubscriptionResponse(
                state.status,
                state.version,
                state.time,
                state.lastError.takeIf { state.status == SubscriptionStatus.FAILED },
                eventStore.countEventsAfter(state.version),
                eventStore.firstEventAfter(state.version)
            )
        }

    suspend fun retry(name: String): Either<ControllerError, Unit> = either {
        val failed = failedState(name)
        val claimed = subscriptionsRepository.compareAndSetState(
            name,
            failed,
            failed.copy(status = SubscriptionStatus.WAITING, time = OffsetDateTime.now())
        )
        ensure(claimed) { SubscriptionNotFailed(name) }
        newEvents.signal()
    }

    suspend fun skip(name: String, version: Long, user: String): Either<ControllerError, Unit> = either {
        val failed = failedState(name)
        val event = ensureNotNull(eventStore.getEvents(failed.version, 1).firstOrNull()?.takeIf { it.version == version }) {
            SubscriptionEventMismatch(name)
        }
        val claimed = subscriptionsRepository.compareAndSetState(
            name,
            failed,
            SubscriptionState(SubscriptionStatus.WAITING, version, OffsetDateTime.now())
        )
        ensure(claimed) { SubscriptionNotFailed(name) }
        logger.info("{} skipped event v{} of subscription {}", user, version, name)
        eventStore.saveFailedEvent(event, "", "Skipped manually by $user: ${failed.lastError}")
        newEvents.signal()
    }

    private suspend fun Raise<ControllerError>.failedState(name: String): SubscriptionState {
        val state = ensureNotNull(subscriptionsRepository.getState(name)) { NotFound(name) }
        ensure(state.status == SubscriptionStatus.FAILED) { SubscriptionNotFailed(name) }
        return state
    }
}
