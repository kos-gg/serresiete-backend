package acceptance.steps

import acceptance.ScenarioVariables
import acceptance.SharedInfrastructure
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncCompletedEvent
import com.kos.eventsourcing.events.repository.EventStoreDatabase
import com.kos.eventsourcing.subscriptions.SubscriptionState
import com.kos.eventsourcing.subscriptions.SubscriptionStatus
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsDatabaseRepository
import io.cucumber.java.en.And
import io.cucumber.java.en.Given
import io.cucumber.java.en.When
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.time.OffsetDateTime
import kotlin.test.assertEquals

class SubscriptionsSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val eventStore = EventStoreDatabase(SharedInfrastructure.db)
    private val subscriptionsRepository = SubscriptionsDatabaseRepository(SharedInfrastructure.db)
    private val failedOperationId = "failed-operation"
    private var failedVersion = 0L

    @Given("the {string} subscription failed with {string} at the next event")
    fun subscriptionFailedAtTheNextEvent(name: String, error: String) {
        runBlocking {
            eventStore.save(Event("/views/view-1", failedOperationId, ViewSyncCompletedEvent("view-1"), "sanxei"))
            failedVersion = eventStore.getEventsByOperationId(failedOperationId).single().version
            subscriptionsRepository.setState(
                name,
                SubscriptionState(SubscriptionStatus.FAILED, failedVersion - 1, OffsetDateTime.now(), error)
            )
        }
    }

    @When("they get the event subscriptions")
    fun getEventSubscriptions() {
        scenarioVariables.response = runBlocking {
            client.get("/api/subscriptions") { scenarioVariables.token?.let { bearerAuth(it) } }
        }
    }

    @When("they retry the {string} subscription")
    fun retry(name: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/subscriptions/$name/retry") { scenarioVariables.token?.let { bearerAuth(it) } }
        }
    }

    @When("they skip the failed event of the {string} subscription")
    fun skipFailedEvent(name: String) = skip(name, """{"version": $failedVersion}""")

    @When("they skip event {int} of the {string} subscription")
    fun skipEvent(version: Int, name: String) = skip(name, """{"version": $version}""")

    @When("they skip an event of the {string} subscription without saying which")
    fun skipWithoutVersion(name: String) = skip(name, "{}")

    @When("they skip an event of the {string} subscription without a body")
    fun skipWithoutBody(name: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/subscriptions/$name/skip") { scenarioVariables.token?.let { bearerAuth(it) } }
        }
    }

    private fun skip(name: String, body: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/subscriptions/$name/skip") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
    }

    @And("the {string} subscription is {string} with error {string}, {int} pending event and the failed event next")
    fun subscriptionIsFailedAtTheFailedEvent(name: String, status: String, error: String, pendingEvents: Int) {
        val subscription = subscription(name)
        val nextEvent = subscription["nextEvent"]!!.jsonObject
        assertEquals(status, subscription["status"]!!.jsonPrimitive.content)
        assertEquals(error, subscription["lastError"]!!.jsonPrimitive.content)
        assertEquals(pendingEvents, subscription["pendingEvents"]!!.jsonPrimitive.int)
        assertEquals(failedVersion, nextEvent["version"]!!.jsonPrimitive.long)
        assertEquals(failedOperationId, nextEvent["operationId"]!!.jsonPrimitive.content)
        assertEquals("/views/view-1", nextEvent["aggregateRoot"]!!.jsonPrimitive.content)
        assertEquals("viewSyncCompleted", nextEvent["eventType"]!!.jsonPrimitive.content)
    }

    @And("the {string} subscription has no error")
    fun subscriptionHasNoError(name: String) {
        assertEquals(JsonNull, subscription(name)["lastError"])
    }

    @And("the {string} subscription is {string} before the failed event")
    fun subscriptionIsBeforeTheFailedEvent(name: String, status: String) {
        val state = runBlocking { subscriptionsRepository.getState(name) }
        assertEquals(SubscriptionStatus.valueOf(status), state?.status)
        assertEquals(failedVersion - 1, state?.version)
    }

    @And("the {string} subscription is {string} after the failed event")
    fun subscriptionIsAfterTheFailedEvent(name: String, status: String) {
        val state = runBlocking { subscriptionsRepository.getState(name) }
        assertEquals(SubscriptionStatus.valueOf(status), state?.status)
        assertEquals(failedVersion, state?.version)
        assertEquals(null, state?.lastError)
    }

    @And("the failed event's operation has failed with {string}")
    fun failedEventsOperationHasFailedWith(message: String) {
        val failed = runBlocking { eventStore.getEventsByOperationId(failedOperationId) }.last().event.eventData
        assertEquals(message, (failed as OperationFailedEvent).error?.message)
    }

    private fun subscription(name: String): JsonObject {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        return Json.parseToJsonElement(body).jsonObject[name]!!.jsonObject
    }
}
