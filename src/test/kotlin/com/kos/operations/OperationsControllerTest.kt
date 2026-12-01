package com.kos.operations

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound
import com.kos.common.error.toProblem
import com.kos.common.getLeftOrNull
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventData
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.eventsourcing.events.OperationEvent
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncCompletedEvent
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.Game
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class OperationsControllerTest {

    private val eventStore = EventStoreInMemory()
    private val controller = OperationsController(OperationsService(eventStore))

    private val operationId = UUID.randomUUID().toString()
    private val aggregateRoot = "/views/view-id"

    private fun ownedEvent(data: EventData) = Event(aggregateRoot, operationId, data, owner = "sanxei")

    @BeforeTest
    fun beforeEach() {
        eventStore.clear()
    }

    @Test
    fun `returns not authorized when client is null`() {
        runBlocking {
            assertEquals(
                NotAuthorized,
                controller.getOperationStatus(null, operationId, setOf(Activities.getOperationStatus)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `returns not enough permissions when activity is missing`() {
        runBlocking {
            assertEquals(
                NotEnoughPermissions("sanxei"),
                controller.getOperationStatus("sanxei", operationId, setOf()).getLeftOrNull()
            )
        }
    }

    @Test
    fun `returns not found when no events exist for the operation`() {
        runBlocking {
            assertEquals(
                NotFound("unknown-op"),
                controller.getOperationStatus("sanxei", "unknown-op", setOf(Activities.getOperationStatus))
                    .getLeftOrNull()
            )
        }
    }

    @Test
    fun `returns not found when the operation belongs to another user`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertEquals(
                NotFound(operationId),
                controller.getOperationStatus("another-user", operationId, setOf(Activities.getOperationStatus))
                    .getLeftOrNull()
            )
        }
    }

    @Test
    fun `returns another user's operation when the client can see any operation`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.FAILED),
                controller.getOperationStatus("admin", operationId, setOf(Activities.getAnyOperationStatus))
                    .getOrNull()
            )
        }
    }

    @Test
    fun `returns pending status for an in-progress operation`() {
        runBlocking {
            eventStore.save(
                ownedEvent(ViewToBeCreatedEvent(
                        UUID.randomUUID().toString(), "view-name", false, listOf(), Game.WOW, "sanxei", false, null
                    )
                )
            )

            assertEquals(
                OperationStatus(operationId, OperationStatusType.PENDING),
                controller.getOperationStatus("sanxei", operationId, setOf(Activities.getOperationStatus)).getOrNull()
            )
        }
    }

    @Test
    fun `returns completed status when sync is done`() {
        runBlocking {
            val viewId = UUID.randomUUID().toString()
            eventStore.save(ownedEvent(ViewSyncCompletedEvent(viewId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.COMPLETED),
                controller.getOperationStatus("sanxei", operationId, setOf(Activities.getOperationStatus)).getOrNull()
            )
        }
    }

    @Test
    fun `returns failed status when operation failed`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertEquals(
                OperationStatus(operationId, OperationStatusType.FAILED),
                controller.getOperationStatus("sanxei", operationId, setOf(Activities.getOperationStatus)).getOrNull()
            )
        }
    }

    private val allOperations = GetOperationsQuery(null, null, null, null, null, includeMetadata = false)

    @Test
    fun `listing operations returns not authorized when client is null`() {
        runBlocking {
            assertEquals(
                NotAuthorized,
                controller.getOperations(null, setOf(Activities.getOperations), allOperations).getLeftOrNull()
            )
        }
    }

    @Test
    fun `listing operations returns not enough permissions without the activity`() {
        runBlocking {
            assertEquals(
                NotEnoughPermissions("sanxei"),
                controller.getOperations("sanxei", setOf(Activities.getAnyOperationStatus), allOperations).getLeftOrNull()
            )
        }
    }

    @Test
    fun `listing operations returns every user's operations with the activity`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))
            eventStore.save(Event(aggregateRoot, "another-op", OperationFailedEvent("another-op"), owner = "another-user"))

            assertEquals(
                listOf("another-op", operationId),
                controller.getOperations("admin", setOf(Activities.getOperations), allOperations).getOrNull()
                    ?.records?.map { it.id }
            )
        }
    }

    @Test
    fun `getting the events of an operation returns not authorized when client is null`() {
        runBlocking {
            assertEquals(
                NotAuthorized,
                controller.getOperationEvents(null, operationId, setOf(Activities.getOperations)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `getting the events of an operation returns not enough permissions without the activity`() {
        runBlocking {
            assertEquals(
                NotEnoughPermissions("sanxei"),
                controller.getOperationEvents("sanxei", operationId, setOf(Activities.getOperationStatus)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `getting the events of an unknown operation returns not found`() {
        runBlocking {
            assertEquals(
                NotFound("unknown-op"),
                controller.getOperationEvents("admin", "unknown-op", setOf(Activities.getOperations)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `getting the events of an operation returns them`() {
        runBlocking {
            eventStore.save(ownedEvent(OperationFailedEvent(operationId)))

            assertEquals(
                listOf("operationFailed"),
                controller.getOperationEvents("admin", operationId, setOf(Activities.getOperations)).getOrNull()
                    ?.map { it.eventType }
            )
        }
    }

    @Test
    fun `operations query params are parsed`() {
        val result = parametersToOperationsQuery(
            parametersOf(
                "owner" to listOf("sanxei"),
                "aggregateRoot" to listOf("/views/"),
                "operationId" to listOf("op"),
                "page" to listOf("2"),
                "limit" to listOf("10"),
                "include" to listOf("metadata")
            )
        )

        assertEquals(Either.Right(GetOperationsQuery("sanxei", "/views/", "op", 2, 10, true)), result)
    }

    @Test
    fun `operations without query params returns every operation without metadata`() {
        assertEquals(Either.Right(allOperations), parametersToOperationsQuery(parametersOf()))
    }

    @Test
    fun `operations with a non positive page is an invalid query param`() {
        val problem = parametersToOperationsQuery(parametersOf("page" to listOf("0"))).leftOrNull()?.toProblem()

        assertEquals(HttpStatusCode.BadRequest.value, problem?.status)
        assertEquals("INVALID_QUERY_PARAMETER", problem?.code)
        assertEquals("invalid query param[page]: 0\nallowed values: [a positive integer]", problem?.detail)
    }

    @Test
    fun `listed operations are serialized as the api expects`() {
        val record = OperationRecord(
            "op", "sanxei", "/views/view-id", "viewToBeCreated", OperationStatusType.PENDING,
            OffsetDateTime.parse("2026-12-01T10:00:00Z"), OffsetDateTime.parse("2026-12-01T10:00:03.120Z"), 1
        )

        assertEquals(
            """{"records":[{"id":"op","owner":"sanxei","aggregateRoot":"/views/view-id","type":"viewToBeCreated","status":"PENDING","startedAt":"2026-12-01T10:00Z","lastEventAt":"2026-12-01T10:00:03.120Z","eventCount":1}]}""",
            Json.encodeToString(GetOperationsResponse(records = listOf(record)))
        )
    }

    @Test
    fun `operation events are serialized with their data as a json object and an explicit null cause`() {
        val event = OperationEvent(
            1, "operationFailed", null, OffsetDateTime.parse("2026-12-01T10:00:00.500Z"),
            Json.parseToJsonElement("""{"operationId":"op"}""")
        )

        assertEquals(
            """[{"version":1,"eventType":"operationFailed","causedBy":null,"timestamp":"2026-12-01T10:00:00.500Z","data":{"operationId":"op"}}]""",
            Json.encodeToString(listOf(event))
        )
    }
}
