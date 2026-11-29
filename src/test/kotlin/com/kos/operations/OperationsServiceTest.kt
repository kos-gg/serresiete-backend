package com.kos.operations

import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.Game
import kotlinx.coroutines.runBlocking
import java.util.*
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OperationsServiceTest {

    private val eventStore = EventStoreInMemory()
    private val service = OperationsService(eventStore)

    private val operationId = UUID.randomUUID().toString()
    private val aggregateRoot = "/credentials/sanxei"

    @BeforeTest
    fun beforeEach() {
        eventStore.clear()
    }

    @Test
    fun `returns null when no events exist for the operation`() {
        runBlocking {
            assertNull(service.getOperationStatus("unknown-op", "sanxei"))
        }
    }

    @Test
    fun `returns pending when events exist but none are completion or failure events`() {
        runBlocking {
            val event = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(), "view-name", false, listOf(), Game.WOW, "sanxei", false, null
            )
            eventStore.save(Event(aggregateRoot, operationId, event))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.PENDING),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns completed when a view sync completed event exists`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(
                Event(
                    aggregateRoot, operationId, ViewToBeCreatedEvent(
                        viewId, "view-name", false, listOf(), Game.WOW, "sanxei", false, null
                    )
                )
            )
            eventStore.save(Event(aggregateRoot, operationId, ViewSyncCompletedEvent(viewId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns completed when a view deleted event exists`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(
                Event(
                    aggregateRoot, operationId, ViewDeletedEvent(
                        viewId, "view-name", "sanxei", listOf(), false, Game.WOW, false
                    )
                )
            )

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns failed when an operation failed event exists`() {
        runBlocking {
            eventStore.save(Event(aggregateRoot, operationId, OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.FAILED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns the failure message when the operation failed`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(), "view-name", false, listOf(), Game.WOW, "sanxei", false, null
            )
            eventStore.save(
                Event(
                    aggregateRoot,
                    operationId,
                    OperationFailedEvent(
                        operationId,
                        EventError(EventType.VIEW_TO_BE_CREATED, 1, payload, "stack", "Character not found")
                    )
                )
            )

            assertEquals(
                OperationStatus(operationId, OperationStatusType.FAILED, error = "Character not found"),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns null when the operation belongs to another user`() {
        runBlocking {
            eventStore.save(Event(aggregateRoot, operationId, OperationFailedEvent(operationId)))

            assertNull(service.getOperationStatus(operationId, "another-user"))
        }
    }

    @Test
    fun `returns the operation of any user when no owner is given`() {
        runBlocking {
            eventStore.save(Event(aggregateRoot, operationId, OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.FAILED),
                service.getOperationStatus(operationId, null)
            )
        }
    }

    @Test
    fun `completion takes precedence over a failure recorded on an earlier attempt`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(Event(aggregateRoot, operationId, OperationFailedEvent(operationId)))
            eventStore.save(Event(aggregateRoot, operationId, ViewSyncCompletedEvent(viewId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `completion takes precedence even when the failure was recorded after it`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(Event(aggregateRoot, operationId, ViewSyncCompletedEvent(viewId)))
            eventStore.save(Event(aggregateRoot, operationId, OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }
}
