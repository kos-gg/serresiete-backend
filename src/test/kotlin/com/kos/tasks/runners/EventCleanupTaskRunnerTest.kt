package com.kos.tasks.runners

import arrow.core.Either
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.SubscriptionState
import com.kos.eventsourcing.subscriptions.SubscriptionStatus
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsInMemoryRepository
import com.kos.tasks.TaskCompleted
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import io.mockk.coVerify
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

class EventCleanupTaskRunnerTest {

    private val eventStore = EventStoreInMemory()
    private val subscriptionsRepo = SubscriptionsInMemoryRepository()
    private val runner = EventCleanupTaskRunner(eventStore, subscriptionsRepo, setOf("views", "entities"))

    private val payload = ViewToBeCreatedEvent(
        UUID.randomUUID().toString(),
        basicSimpleWowView.name,
        basicSimpleWowView.published,
        listOf(),
        basicSimpleWowView.game,
        basicSimpleWowView.owners.single(),
        basicSimpleWowView.featured,
        null
    )

    @Test
    fun `cleanup is skipped and recorded as successful when there are no subscriptions`() = runBlocking {
        eventStore.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))

        val result = runner.run(null)

        assertEquals(Either.Right(TaskCompleted()), result)
        assertEquals(1, eventStore.getEvents(null).toList().size)
    }

    @Test
    fun `cleanup uses the least advanced subscription version as the deletion bound`() =
        runBlocking {
            eventStore.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            eventStore.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            subscriptionsRepo.withState(
                mapOf(
                    "views" to SubscriptionState(SubscriptionStatus.WAITING, 2, OffsetDateTime.now()),
                    "entities" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now())
                )
            )

            val result = runner.run(null)

            assertEquals(Either.Right(TaskCompleted()), result)
            assertEquals(2, eventStore.getEvents(null).toList().size)
        }

    @Test
    fun `cleanup ignores subscriptions the application no longer runs`() =
        runBlocking {
            val store = spyk(EventStoreInMemory())
            subscriptionsRepo.withState(
                mapOf(
                    "views" to SubscriptionState(SubscriptionStatus.WAITING, 5, OffsetDateTime.now()),
                    "entities" to SubscriptionState(SubscriptionStatus.WAITING, 7, OffsetDateTime.now()),
                    "removed-subscription" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now())
                )
            )

            EventCleanupTaskRunner(store, subscriptionsRepo, setOf("views", "entities")).run(null)

            coVerify { store.deleteEventsOlderThan(any(), 5) }
        }
}
