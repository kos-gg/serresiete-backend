package com.kos.operations

import com.kos.entities.domain.WowEntityRequest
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
    private val aggregateRoot = "/views/view-id"

    private fun ownedEvent(data: EventData) = Event(aggregateRoot, operationId, data, owner = "sanxei")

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
            eventStore.save(ownedEvent(event))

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
                ownedEvent(
                    ViewToBeCreatedEvent(
                        viewId, "view-name", false, listOf(), Game.WOW, "sanxei", false, null
                    )
                )
            )
            eventStore.save(ownedEvent(ViewSyncCompletedEvent(viewId)))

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
                ownedEvent(
                    ViewDeletedEvent(
                        viewId, "view-name", listOf("sanxei"), listOf(), false, Game.WOW, false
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
    fun `joining a view completes once the owner has joined`() {
        runBlocking {
            eventStore.save(ownedEvent(ViewOwnerToBeJoinedEvent("view-id", "sanxei")))
            assertEquals(OperationStatusType.PENDING, service.getOperationStatus(operationId, "sanxei")?.status)

            eventStore.save(ownedEvent(ViewOwnerJoinedEvent("view-id", "sanxei")))
            assertEquals(OperationStatusType.COMPLETED, service.getOperationStatus(operationId, "sanxei")?.status)
        }
    }

    @Test
    fun `leaving a view completes once the owner has left`() {
        runBlocking {
            eventStore.save(ownedEvent(ViewOwnerToBeLeftEvent("view-id", "sanxei")))
            assertEquals(OperationStatusType.PENDING, service.getOperationStatus(operationId, "sanxei")?.status)

            eventStore.save(ownedEvent(ViewOwnerLeftEvent("view-id", "sanxei")))
            assertEquals(OperationStatusType.COMPLETED, service.getOperationStatus(operationId, "sanxei")?.status)
        }
    }

    @Test
    fun `returns failed when an operation failed event exists`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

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
                ownedEvent(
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
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertNull(service.getOperationStatus(operationId, "another-user"))
        }
    }

    @Test
    fun `an operation is found by its owner whatever its aggregate root`() {
        runBlocking {
            val request = WowEntityRequest("sanxei", "eu", "silvermoon")
            eventStore.save(Event("/entity/3", operationId, RequestToBeSynced(request, Game.WOW), owner = "sanxei"))
            eventStore.save(
                Event(
                    "/entity/3",
                    operationId,
                    EntitySyncCompletedEvent(request, Game.WOW),
                    owner = "sanxei"
                )
            )

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `a completed view operation reports the characters that could not be checked`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            val unchecked = WowEntityRequest("b", "eu", "r")
            eventStore.save(
                ownedEvent(
                    ViewCreatedEvent(
                        viewId,
                        "view-name",
                        "sanxei",
                        listOf(1),
                        false,
                        Game.WOW,
                        false,
                        null,
                        listOf(unchecked)
                    )
                )
            )
            eventStore.save(ownedEvent(ViewSyncCompletedEvent(viewId)))

            assertEquals(
                OperationStatus(
                    operationId,
                    OperationStatusType.COMPLETED,
                    uncheckedEntities = listOf(unchecked.toResponse())
                ),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    @Test
    fun `returns the operation of any user when no owner is given`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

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
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))
            eventStore.save(ownedEvent(ViewSyncCompletedEvent(viewId)))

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
            eventStore.save(ownedEvent(ViewSyncCompletedEvent(viewId)))
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                service.getOperationStatus(operationId, "sanxei")
            )
        }
    }

    private val allOperations = GetOperationsQuery(null, null, null, null, null, includeMetadata = false)

    @Test
    fun `operations are listed with the status of their events`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            val toBeCreated =
                ViewToBeCreatedEvent(viewId, "view-name", false, listOf(), Game.WOW, "sanxei", false, null)
            eventStore.save(Event(aggregateRoot, "completed-op", toBeCreated, "sanxei"))
            eventStore.save(
                Event(
                    aggregateRoot,
                    "completed-op",
                    ViewSyncCompletedEvent(viewId),
                    "sanxei",
                    causedBy = 1
                )
            )
            eventStore.save(Event(aggregateRoot, "failed-op", toBeCreated, "sanxei"))
            eventStore.save(
                Event(
                    aggregateRoot,
                    "failed-op",
                    OperationFailedEvent("failed-op"),
                    "sanxei",
                    causedBy = 3
                )
            )
            eventStore.save(Event(aggregateRoot, "pending-op", toBeCreated, "sanxei"))

            val response = service.getOperations(allOperations)

            assertNull(response.metadata)
            assertEquals(
                listOf(
                    "pending-op" to OperationStatusType.PENDING,
                    "failed-op" to OperationStatusType.FAILED,
                    "completed-op" to OperationStatusType.COMPLETED
                ),
                response.records.map { it.id to it.status }
            )
        }
    }

    @Test
    fun `approving a registration is pending until its link is sent`() {
        runBlocking {
            eventStore.save(Event("/registrations/1", operationId, RegistrationApprovedEvent("1"), "admin"))
            assertEquals(OperationStatusType.PENDING, service.getOperationStatus(operationId, "admin")?.status)

            eventStore.save(Event("/registrations/1", operationId, RegistrationLinkSentEvent("1"), "admin"))
            assertEquals(OperationStatusType.COMPLETED, service.getOperationStatus(operationId, "admin")?.status)
        }
    }

    @Test
    fun `an operation is listed with its first event type, owner, aggregate root, times and event count`() {
        runBlocking {
            val request = WowEntityRequest("sanxei", "eu", "silvermoon")
            eventStore.save(Event("/entity/3", operationId, RequestToBeSynced(request, Game.WOW), owner = "sanxei"))
            eventStore.save(
                Event(
                    "/entity/3",
                    operationId,
                    EntitySyncCompletedEvent(request, Game.WOW),
                    owner = "sanxei",
                    causedBy = 1
                )
            )
            val events = eventStore.getOperationEvents(operationId)

            assertEquals(
                OperationRecord(
                    operationId,
                    "sanxei",
                    "/entity/3",
                    "requestToBeSynced",
                    OperationStatusType.COMPLETED,
                    events.first().timestamp,
                    events.last().timestamp,
                    2
                ),
                service.getOperations(allOperations).records.single()
            )
        }
    }

    @Test
    fun `operations come with the total count when metadata is requested`() {
        runBlocking {
            eventStore.save(Event(aggregateRoot, "op-1", OperationFailedEvent("op-1"), "sanxei"))
            eventStore.save(Event(aggregateRoot, "op-2", OperationFailedEvent("op-2"), "sanxei"))

            val response = service.getOperations(allOperations.copy(limit = 1, includeMetadata = true))

            assertEquals(OperationsMetadata(2), response.metadata)
            assertEquals(listOf("op-2"), response.records.map { it.id })
        }
    }

    @Test
    fun `the events of an operation are returned with their cause`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(
                ownedEvent(
                    ViewToBeCreatedEvent(
                        viewId,
                        "view-name",
                        false,
                        listOf(),
                        Game.WOW,
                        "sanxei",
                        false,
                        null
                    )
                )
            )
            eventStore.save(Event(aggregateRoot, operationId, ViewSyncCompletedEvent(viewId), "sanxei", causedBy = 1))

            assertEquals(
                listOf(Triple(1L, "viewToBeCreated", null), Triple(2L, "viewSyncCompleted", 1L)),
                service.getOperationEvents(operationId).map { Triple(it.version, it.eventType, it.causedBy) }
            )
        }
    }

    @Test
    fun `a password reset is pending until its link is sent`() {
        runBlocking {
            eventStore.save(Event("/password-resets/1", operationId, PasswordResetRequestedEvent("1"), "service"))
            assertEquals(OperationStatusType.PENDING, service.getOperationStatus(operationId, "service")?.status)

            eventStore.save(Event("/password-resets/1", operationId, PasswordResetLinkSentEvent("1"), "service"))
            assertEquals(OperationStatusType.COMPLETED, service.getOperationStatus(operationId, "service")?.status)
        }
    }
}
