package acceptance.steps

import acceptance.MockConfig
import acceptance.ScenarioVariables
import acceptance.SharedInfrastructure
import acceptance.WowRosterMember
import acceptance.acceptanceClassicMode
import arrow.core.getOrElse
import com.kos.auth.Authorization
import com.kos.auth.repository.AuthDatabaseRepository
import com.kos.common.getOrThrow
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.entities.domain.LolEnrichedEntityRequest
import com.kos.entities.domain.LolEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntity
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.guilds.WowForeverGuild
import com.kos.entities.guilds.WowGuild
import com.kos.entities.guilds.repository.WowGuildsDatabaseRepository
import com.kos.entities.repository.EntitiesDatabaseRepository
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonDatabaseRepository
import com.kos.tasks.Status
import com.kos.tasks.Task
import com.kos.tasks.TaskStatus
import com.kos.tasks.TaskType
import com.kos.tasks.repository.TasksDatabaseRepository
import com.kos.views.Game
import com.kos.views.SimpleView
import com.kos.views.ViewEntity
import com.kos.views.WowClassicExtraArguments
import com.kos.views.repository.ViewsDatabaseRepository
import com.kos.views.repository.ViewsState
import io.cucumber.java.en.And
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import io.ktor.client.call.*
import io.ktor.client.statement.*
import io.ktor.client.request.*
import io.ktor.http.*
import java.time.OffsetDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class TasksSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val db = SharedInfrastructure.db

    private val wowGuildViewId = "test-view-id"
    private val wowGuildViewId2 = "test-view-id-2"
    private val wowGuildName = "Method"
    private val wowGuildRealm = "Twisting-Nether"
    private val wowGuildRegion = "eu"
    private val wowGuildExistingMemberName = "Sanxei"
    private val wowGuildExistingMemberBlizzardId = 201L
    private val wowGuildNewMemberName = "Newmember"
    private val wowForeverGuildViewId = "forever-guild-view-id"
    private val wowForeverRenamedMemberBlizzardId = 590617L
    private val wowForeverDepartedMemberBlizzardId = 1L

    @And("an expired token exists for {string} in the database")
    fun expiredTokenExistsForUser(username: String) {
        val authRepo = AuthDatabaseRepository(db)
        runBlocking {
            authRepo.withState(
                listOf(
                    Authorization(
                        userName = username,
                        token = "expired-token-$username",
                        lastUsed = OffsetDateTime.now().minusDays(10),
                        validUntil = OffsetDateTime.now().minusDays(5),
                        isAccess = true
                    )
                )
            )
        }
    }

    @And("an old task record exists in the database")
    fun oldTaskRecordExists() {
        val tasksRepo = TasksDatabaseRepository(db)
        runBlocking {
            tasksRepo.withState(
                listOf(
                    Task(
                        id = "old-task-id",
                        type = TaskType.TOKEN_CLEANUP_TASK,
                        taskStatus = TaskStatus(Status.SUCCESSFUL),
                        inserted = OffsetDateTime.now().minusDays(10)
                    )
                )
            )
        }
    }

    @When("they run the {string} task")
    fun theyRunTask(taskType: String) {
        val type = TaskType.fromString(taskType).getOrElse { error("Unknown task type: $taskType") }
        scenarioVariables.response = runBlocking {
            client.post("/api/tasks") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"type":"${type.name}"}""")
            }
        }
    }

    @Then("the task completes with status {string}")
    fun taskCompletesWithStatus(expectedStatus: String) {
        val taskId = runBlocking { scenarioVariables.response.body<Map<String, String>>()["id"]!! }

        runBlocking {
            assertUntil(5, 1000) {
                val response = client.get("/api/tasks/$taskId") {
                    scenarioVariables.token?.let { bearerAuth(it) }
                }
                assertEquals(HttpStatusCode.OK, response.status)
                val task = response.body<Task>()
                assertEquals(Status.fromString(expectedStatus.lowercase()).getOrThrow(), task.taskStatus.status)
            }
        }
    }

    @And("the task error has detail {string} and no arguments")
    fun taskErrorHasDetailAndNoArguments(detail: String) {
        val error = currentTaskJson()["error"]!!.jsonObject
        assertEquals(detail, error["detail"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, error["arguments"])
    }

    @And("the task has no error")
    fun taskHasNoError() {
        assertFalse(currentTaskJson().containsKey("error"))
    }

    private fun currentTaskJson(): JsonObject = runBlocking {
        val taskId = scenarioVariables.response.body<Map<String, String>>()["id"]!!
        val response = client.get("/api/tasks/$taskId") {
            scenarioVariables.token?.let { bearerAuth(it) }
        }
        Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }

    @And("the expired token for {string} has been removed")
    fun expiredTokenHasBeenRemoved(username: String) {
        val authRepo = AuthDatabaseRepository(db)
        runBlocking {
            val tokens = authRepo.state()
            assertTrue(
                tokens.none { it.userName == username },
                "Expected no tokens for $username but found some"
            )
        }
    }

    @Then("the old task record has been removed")
    fun oldTaskRecordHasBeenRemoved() {
        val tasksRepo = TasksDatabaseRepository(db)
        runBlocking {
            val task = tasksRepo.getTask("old-task-id")
            assertNull(task, "Expected old task to be removed but it still exists")
        }
    }

    @And("a WOW_CLASSIC guild {string} on realm {string} region {string} is associated with view {string}")
    fun wowClassicGuildExistsForView(guildName: String, realm: String, region: String, viewId: String) {
        val viewsRepo = ViewsDatabaseRepository(db)
        val guildsRepo = WowGuildsDatabaseRepository(db)
        runBlocking {
            viewsRepo.withState(
                ViewsState(
                    views = listOf(SimpleView(
                            viewId, "Test View", "sanxei", false, emptyList(), Game.WOW_CLASSIC, false,
                            WowClassicExtraArguments(acceptanceClassicMode, isGuild = true)
                        )),
                    viewEntities = emptyList()
                )
            )
            guildsRepo.insertGuild(WowGuild(guildName, realm, region, 12345), viewId, Game.WOW_CLASSIC)
        }
    }

    @Then("WOW_CLASSIC entities exist for the guild members")
    fun wowClassicEntitiesExistForGuildMembers() {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        runBlocking {
            val entities = entitiesRepo.get(Game.WOW_CLASSIC)
            assertTrue(entities.isNotEmpty(), "Expected WOW_CLASSIC entities to be inserted after guild update")
        }
    }

    @And("a WOW guild view exists in the repository with entities associated")
    fun wowGuildViewExistsWithEntitiesAssociated() {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val existingEntity = runBlocking {
            entitiesRepo.insert(
                listOf(
                    WowEntityRequest(wowGuildExistingMemberName, wowGuildRegion, wowGuildRealm, wowGuildExistingMemberBlizzardId),
                    WowEntityRequest("Kakarona", wowGuildRegion, wowGuildRealm, 203)
                ), Game.WOW
            )
        }.first()

        val viewsRepo = ViewsDatabaseRepository(db)
        val guildsRepo = WowGuildsDatabaseRepository(db)
        runBlocking {
            viewsRepo.withState(
                ViewsState(
                    views = listOf(
                        SimpleView(
                            wowGuildViewId, "Test View", "sanxei", false, listOf(existingEntity.id), Game.WOW, false
                        )
                    ),
                    viewEntities = listOf(ViewEntity(existingEntity.id, wowGuildViewId, null))
                )
            )
            guildsRepo.insertGuild(WowGuild(wowGuildName, wowGuildRealm, wowGuildRegion, 12345), wowGuildViewId, Game.WOW)
        }
    }

    @And("two WOW guild views exist in the repository tracking the same guild")
    fun twoWowGuildViewsExistTrackingTheSameGuild() {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val existingEntity = runBlocking {
            entitiesRepo.insert(
                listOf(
                    WowEntityRequest(wowGuildExistingMemberName, wowGuildRegion, wowGuildRealm, wowGuildExistingMemberBlizzardId),
                    WowEntityRequest("Kakarona", wowGuildRegion, wowGuildRealm, 203)
                ), Game.WOW
            )
        }.first()

        val viewsRepo = ViewsDatabaseRepository(db)
        val guildsRepo = WowGuildsDatabaseRepository(db)
        runBlocking {
            viewsRepo.withState(
                ViewsState(
                    views = listOf(
                        SimpleView(
                            wowGuildViewId, "Test View A", "sanxei", false, listOf(existingEntity.id), Game.WOW, false
                        ),
                        SimpleView(
                            wowGuildViewId2, "Test View B", "sanxei", false, listOf(existingEntity.id), Game.WOW, false
                        )
                    ),
                    viewEntities = listOf(
                        ViewEntity(existingEntity.id, wowGuildViewId, null),
                        ViewEntity(existingEntity.id, wowGuildViewId2, null)
                    )
                )
            )
            guildsRepo.insertGuild(WowGuild(wowGuildName, wowGuildRealm, wowGuildRegion, 12345), wowGuildViewId, Game.WOW)
            guildsRepo.insertGuild(WowGuild(wowGuildName, wowGuildRealm, wowGuildRegion, 12345), wowGuildViewId2, Game.WOW)
        }
    }

    @And("a WOW_FOREVER guild view tracks {string} with a renamed member and a member who left the guild")
    fun wowForeverGuildViewWithRenamedAndDepartedMembers(guildName: String) {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val viewsRepo = ViewsDatabaseRepository(db)
        val guildsRepo = WowGuildsDatabaseRepository(db)
        runBlocking {
            val tracked = entitiesRepo.insert(
                listOf(
                    WowForeverEntityRequest("oldname", "oldsurname", "eu", wowForeverRenamedMemberBlizzardId),
                    WowForeverEntityRequest("sanxei", "fuera", "eu", wowForeverDepartedMemberBlizzardId)
                ),
                Game.WOW_FOREVER
            )
            viewsRepo.withState(
                ViewsState(
                    views = listOf(
                        SimpleView(
                            wowForeverGuildViewId, "Test View", "sanxei", false,
                            tracked.map { it.id }, Game.WOW_FOREVER, false
                        )
                    ),
                    viewEntities = tracked.map { ViewEntity(it.id, wowForeverGuildViewId, null) }
                )
            )
            guildsRepo.insertGuild(WowForeverGuild(guildName, "eu", 104078), wowForeverGuildViewId, Game.WOW_FOREVER)
        }
    }

    @Then("the WOW_FOREVER guild view has the {int} roster members, the renamed one renamed in place and not the one who left")
    fun wowForeverGuildViewHasCurrentRoster(members: Int) {
        val viewsRepo = ViewsDatabaseRepository(db)
        val entitiesRepo = EntitiesDatabaseRepository(db)
        runBlocking {
            val viewMembers = viewsRepo.get(wowForeverGuildViewId)!!.entitiesIds.toSet()
            val tracked = entitiesRepo.get(Game.WOW_FOREVER).map { it as WowForeverEntity }
            val renamed = tracked.single { it.blizzardId == wowForeverRenamedMemberBlizzardId }
            val departed = tracked.single { it.blizzardId == wowForeverDepartedMemberBlizzardId }

            assertEquals(members, viewMembers.size)
            assertEquals("embo" to "zug", renamed.name to renamed.surname)
            assertTrue(renamed.id in viewMembers)
            assertFalse(departed.id in viewMembers)
        }
    }

    @And("the current roster is retrieved from the Blizzard API")
    fun theCurrentRosterIsRetrievedFromBlizzard() {
        MockConfig.wowGuildRosterMembers = listOf(
            WowRosterMember(wowGuildExistingMemberName, 90, wowGuildExistingMemberBlizzardId),
            WowRosterMember(wowGuildNewMemberName, 90, 202)
        )
    }

    @When("the WOW guild updater is processed")
    fun theWowGuildUpdaterIsProcessed() {
        scenarioVariables.response = runBlocking {
            client.post("/api/tasks") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"type":"${TaskType.UPDATE_WOW_GUILDS.name}"}""")
            }
        }
    }

    @Then("the associated view is updated with the current roster")
    fun theAssociatedViewIsUpdatedWithCurrentRoster() {
        val viewsRepo = ViewsDatabaseRepository(db)
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val expectedNames = setOf(wowGuildExistingMemberName.lowercase(), wowGuildNewMemberName.lowercase())
        runBlocking {
            assertUntil(5, 1000) {
                val view = viewsRepo.get(wowGuildViewId)!!
                val entityNames = entitiesRepo.get(Game.WOW)
                    .filter { it.id in view.entitiesIds }
                    .map { it.name }
                    .toSet()
                assertEquals(expectedNames, entityNames)
            }
        }
    }

    @Then("both associated views are updated with the current roster")
    fun bothAssociatedViewsAreUpdatedWithCurrentRoster() {
        val viewsRepo = ViewsDatabaseRepository(db)
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val expectedNames = setOf(wowGuildExistingMemberName.lowercase(), wowGuildNewMemberName.lowercase())
        runBlocking {
            assertUntil(5, 1000) {
                listOf(wowGuildViewId, wowGuildViewId2).forEach { viewId ->
                    val view = viewsRepo.get(viewId)!!
                    val entityNames = entitiesRepo.get(Game.WOW)
                        .filter { it.id in view.entitiesIds }
                        .map { it.name }
                        .toSet()
                    assertEquals(expectedNames, entityNames)
                }
            }
        }
    }

    @Then("the data cache is empty")
    fun dataCacheIsEmpty() {
        val dataCacheRepo = DataCacheDatabaseRepository(db)
        runBlocking {
            val entries = dataCacheRepo.state()
            assertTrue(entries.isEmpty(), "Expected data cache to be empty but found ${entries.size} entries")
        }
    }

    @When("they run the {string} task with viewId {string}")
    fun theyRunTaskWithViewId(taskType: String, viewId: String) {
        val type = TaskType.fromString(taskType).getOrElse { error("Unknown task type: $taskType") }
        scenarioVariables.response = runBlocking {
            client.post("/api/tasks") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"type":"${type.name}","arguments":{"viewId":"$viewId"}}""")
            }
        }
    }

    @And("a LOL view {string} exists")
    fun lolViewExists(viewId: String) {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val entity = runBlocking {
            entitiesRepo.insert(
                listOf(
                    LolEnrichedEntityRequest(
                        "GTP ZeroMVPs",
                        "EUW",
                        "test-puuid-GTP-ZeroMVPs",
                        0,
                        0
                    )
                ), Game.LOL
            )
        }.first()

        val viewsRepo = ViewsDatabaseRepository(db)
        runBlocking {
            viewsRepo.withState(
                ViewsState(
                    views = listOf(
                        SimpleView(
                            viewId,
                            "Test LOL View",
                            "sanxei",
                            false,
                            listOf(entity.id),
                            Game.LOL,
                            false
                        )
                    ),
                    viewEntities = listOf(ViewEntity(entity.id, viewId, null))
                )
            )
        }
    }

    @Then("the LOL entity has been renamed to {string} {string}")
    fun lolEntityHasBeenRenamed(newName: String, newTag: String) {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        runBlocking {
            val entities = entitiesRepo.get(Game.LOL)
            assertTrue(
                entities.any { (it as? LolEntity)?.let { e -> e.name == newName && e.tag == newTag } == true },
                "Expected a LOL entity renamed to $newName#$newTag but found: $entities"
            )
        }
    }

    @Then("a new WOW season {string} has been added")
    fun newWowSeasonHasBeenAdded(seasonName: String) {
        val seasonRepo = WowSeasonDatabaseRepository(db)
        runBlocking {
            val seasons = seasonRepo.state().wowSeasons
            assertTrue(
                seasons.any { it.name == seasonName },
                "Expected a WOW season named \"$seasonName\" to have been added but found: ${seasons.map { it.name }}"
            )
        }
    }

    @And("a LOL view {string} was recently synced")
    fun lolViewWasRecentlySynced(viewId: String) {
        val viewsRepo = ViewsDatabaseRepository(db)
        runBlocking {
            viewsRepo.withState(
                ViewsState(
                    views = listOf(
                        SimpleView(
                            viewId, "Test LOL View", "sanxei", false, emptyList(), Game.LOL, false,
                            lastSyncedAt = OffsetDateTime.now().minusSeconds(10)
                        )
                    ),
                    viewEntities = emptyList()
                )
            )
        }
    }

    @Then("the task completes with status {string} and a retryAfter timestamp")
    fun taskCompletesWithStatusAndRetryAfter(expectedStatus: String) {
        val taskId = runBlocking { scenarioVariables.response.body<Map<String, String>>()["id"]!! }

        runBlocking {
            assertUntil(5, 1000) {
                val response = client.get("/api/tasks/$taskId") {
                    scenarioVariables.token?.let { bearerAuth(it) }
                }
                assertEquals(HttpStatusCode.OK, response.status)
                val task = response.body<Task>()
                assertEquals(Status.fromString(expectedStatus.lowercase()).getOrThrow(), task.taskStatus.status)
                assertTrue(task.taskStatus.retryAfter != null, "Expected retryAfter to be set")
            }
        }
    }
}
