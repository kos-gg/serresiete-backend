package acceptance.steps

import acceptance.*
import com.kos.entities.groups.WowGuild
import com.kos.entities.groups.repository.WowGuildsDatabaseRepository
import com.kos.views.*
import com.kos.views.repository.ViewsDatabaseRepository
import com.kos.views.repository.ViewsState
import io.cucumber.java.en.And
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.util.*
import kotlin.test.assertEquals

class ViewsSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val db = SharedInfrastructure.db

    @When("they create a {string} view")
    fun createView(game: String) {
        val resolvedGame = game.toGame()
        scenarioVariables.game = resolvedGame
        scenarioVariables.response = runBlocking {
            client.post("/api/views") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(
                    ViewRequest(
                        name = "My View",
                        published = false,
                        entities = emptyList(),
                        game = resolvedGame,
                        featured = false,
                        extraArguments = resolvedGame.viewExtraArguments()
                    )
                )
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            val json = Json.parseToJsonElement(body).jsonObject
            scenarioVariables.operationId = json["id"]!!.jsonPrimitive.content
            scenarioVariables.viewId = json["resourceId"]!!.jsonPrimitive.content
        }
    }

    @When("they create a WOW_CLASSIC view without a mode")
    fun createWowClassicViewWithoutMode() {
        scenarioVariables.response = runBlocking {
            client.post("/api/views") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(
                    ViewRequest(
                        name = "My View",
                        published = false,
                        entities = emptyList(),
                        game = Game.WOW_CLASSIC,
                        featured = false
                    )
                )
            }
        }
    }

    // One entity already exists in the database (resolver should find it via the repository)
    // and one is new (resolver has to confirm it against the third party) - see TestData.kt.
    @When("they create a {string} view with an existing and a new entity")
    fun createViewWithExistingAndNewEntity(game: String) {
        val resolvedGame = game.toGame()
        scenarioVariables.game = resolvedGame
        val entities = listOf(existingEntityRow(resolvedGame), newEntityRow(resolvedGame))
            .map { resolvedGame.entityRequestJson(it) }
        val requestBody = buildJsonObject {
            put("name", "My View")
            put("published", false)
            put("entities", JsonArray(entities))
            put("game", resolvedGame.name)
            put("featured", false)
            resolvedGame.viewExtraArgumentsJson()?.let { put("extraArguments", it) }
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/views") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            val json = Json.parseToJsonElement(body).jsonObject
            scenarioVariables.operationId = json["id"]!!.jsonPrimitive.content
            scenarioVariables.viewId = json["resourceId"]!!.jsonPrimitive.content
        }
    }

    private var firstGuildViewId: String? = null

    @Given("a WOW guild roster is available from the Blizzard API")
    fun wowGuildRosterIsAvailable() {
        MockConfig.wowGuildRosterMembers =
            listOf(WowRosterMember("Kakarona", 90, 101), WowRosterMember("Threndil", 90, 102))
    }

    @When("they create a {word} guild view for {string}")
    fun createGuildView(game: String, guildName: String) {
        postCreateGuildView(game.toGame(), guildRequestJson(game.toGame(), guildName))
    }

    @When("they create a second {word} guild view for {string}")
    fun createSecondGuildView(game: String, guildName: String) {
        firstGuildViewId = scenarioVariables.viewId
        postCreateGuildView(game.toGame(), guildRequestJson(game.toGame(), guildName))
    }

    private var groupOfViewData: JsonObject? = null

    @Given("they read the group of the guild view from its data")
    fun readGroupFromViewData() {
        val viewData = runBlocking {
            client.get("/api/views/${scenarioVariables.viewId}/data") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }.bodyAsText()
        }
        groupOfViewData = Json.parseToJsonElement(viewData).jsonObject["group"]!!.jsonObject
    }

    @When("they create a WOW guild view with that group")
    fun createGuildViewWithGroupOfViewData() {
        firstGuildViewId = scenarioVariables.viewId
        postCreateGuildView(
            Game.WOW,
            JsonObject(groupOfViewData!!.filterKeys { it in setOf("type", "name", "region", "realm") })
        )
    }

    @When("they create a WOW_FOREVER guild view for {string} with surname {string}")
    fun createWowForeverGuildViewWithSurname(guildName: String, surname: String) {
        postCreateGuildView(
            Game.WOW_FOREVER,
            buildJsonObject {
                put("type", "wow_forever")
                put("name", guildName)
                put("surname", surname)
                put("region", "eu")
            }
        )
    }

    private fun guildRequestJson(game: Game, guildName: String) = when (game) {
        Game.WOW -> buildJsonObject {
            put("type", "wow")
            put("name", guildName)
            put("region", "eu")
            put("realm", "twisting-nether")
        }

        Game.WOW_FOREVER -> buildJsonObject {
            put("type", "wow_forever")
            put("name", guildName)
            put("region", "eu")
        }

        Game.WOW_CLASSIC, Game.LOL -> error("$game guild views are not covered by acceptance tests")
    }

    private fun postCreateGuildView(game: Game, guildRequest: JsonObject) {
        scenarioVariables.game = game
        val requestBody = buildJsonObject {
            put("name", "guild roster")
            put("published", true)
            put("entities", JsonArray(listOf(guildRequest)))
            put("game", game.name)
            put("featured", false)
            put(
                "extraArguments",
                buildJsonObject {
                    put("type", "wow")
                    put("isGuild", true)
                }
            )
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/views") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            val json = Json.parseToJsonElement(body).jsonObject
            scenarioVariables.operationId = json["id"]!!.jsonPrimitive.content
            scenarioVariables.viewId = json["resourceId"]!!.jsonPrimitive.content
        }
    }

    @Then("the WOW_FOREVER guild view has {int} members")
    fun wowForeverGuildViewHasMembers(members: Int) {
        val viewsRepo = ViewsDatabaseRepository(db)
        val guildsRepo = WowGuildsDatabaseRepository(db)
        runBlocking {
            assertUntil(5, 1000) {
                assertEquals(members, viewsRepo.get(scenarioVariables.viewId!!)!!.entitiesIds.size)
                assertEquals(
                    listOf(scenarioVariables.viewId),
                    guildsRepo.getTracked(Game.WOW_FOREVER).map { it.second })
            }
        }
    }

    @Given("a WOW guild view for {string} owned by {string}")
    fun wowGuildViewOwnedBy(guildName: String, owners: String) {
        val viewId = UUID.randomUUID().toString()
        val guildView = SimpleView(
            viewId, guildName, owners.split(",").map { it.trim() }, true, listOf(), Game.WOW, false,
            WowExtraArguments(isGuild = true)
        )
        runBlocking {
            ViewsDatabaseRepository(db).withState(ViewsState(listOf(guildView), listOf()))
            WowGuildsDatabaseRepository(db).insert(
                WowGuild(guildName.lowercase(), "twisting-nether", "eu", 999L), viewId, Game.WOW
            )
        }
        scenarioVariables.game = Game.WOW
        scenarioVariables.viewId = viewId
    }

    @Then("the operation is on the first guild view")
    fun operationIsOnFirstGuildView() {
        assertEquals(firstGuildViewId, scenarioVariables.viewId)
    }

    @Then("the view is owned by {string}")
    fun viewIsOwnedBy(owners: String) {
        val view = runBlocking { ViewsDatabaseRepository(db).get(scenarioVariables.viewId!!) }
        assertEquals(owners.split(",").map { it.trim() }, view?.owners)
    }

    @Then("the guild view no longer exists")
    fun guildViewNoLongerExists() {
        runBlocking {
            assertEquals(null, ViewsDatabaseRepository(db).get(scenarioVariables.viewId!!))
            assertEquals(listOf(), WowGuildsDatabaseRepository(db).getTracked(Game.WOW))
        }
    }

    @Then("the response detail is the first guild view id")
    fun responseDetailIsFirstGuildViewId() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        assertEquals(firstGuildViewId, Json.parseToJsonElement(body).jsonObject["detail"]!!.jsonPrimitive.content)
    }

    @Given("they have an existing {string} view")
    fun existingView(game: String) {
        createView(game)
        processViewsSubscription()
    }

    @And("the views subscription processes pending events")
    fun processViewsSubscription() {
        runBlocking { SharedInfrastructure.subscriptions.views.processPendingEvents() }
    }

    @And("the sync subscription processes pending events")
    fun processSyncSubscription() {
        runBlocking {
            when (scenarioVariables.game) {
                Game.LOL -> SharedInfrastructure.subscriptions.syncLol.processPendingEvents()
                Game.WOW -> SharedInfrastructure.subscriptions.syncWow.processPendingEvents()
                Game.WOW_CLASSIC -> SharedInfrastructure.subscriptions.syncWowClassic.processPendingEvents()
                Game.WOW_FOREVER -> SharedInfrastructure.subscriptions.syncWowForever.processPendingEvents()
                null -> error("No game set in scenario variables")
            }
        }
    }

    @When("they GET the created view")
    fun getCreatedView() {
        scenarioVariables.response = runBlocking {
            client.get("/api/views/${scenarioVariables.viewId}") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    @When("they edit the created view to be named {string}")
    fun editCreatedView(name: String) {
        scenarioVariables.response = runBlocking {
            client.put("/api/views/${scenarioVariables.viewId}") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(
                    ViewRequest(
                        name = name,
                        published = false,
                        entities = emptyList(),
                        game = scenarioVariables.game!!,
                        featured = false
                    )
                )
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            scenarioVariables.operationId = Json.parseToJsonElement(body).jsonObject["id"]!!.jsonPrimitive.content
        }
    }

    @When("they edit a view at {string} to be named {string}")
    fun editViewAtPath(path: String, name: String) {
        scenarioVariables.response = runBlocking {
            client.put(path) {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(
                    ViewRequest(
                        name = name,
                        published = false,
                        entities = emptyList(),
                        game = Game.LOL,
                        featured = false
                    )
                )
            }
        }
    }

    @When("they patch the created view to be named {string}")
    fun patchCreatedView(name: String) {
        scenarioVariables.response = runBlocking {
            client.patch("/api/views/${scenarioVariables.viewId}") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(ViewPatchRequest(name = name, game = scenarioVariables.game!!))
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            scenarioVariables.operationId = Json.parseToJsonElement(body).jsonObject["id"]!!.jsonPrimitive.content
        }
    }

    @When("they DELETE the created view")
    fun deleteCreatedView() {
        scenarioVariables.response = runBlocking {
            client.delete("/api/views/${scenarioVariables.viewId}") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            scenarioVariables.operationId = Json.parseToJsonElement(body).jsonObject["id"]!!.jsonPrimitive.content
        }
    }

    @When("they follow the created view")
    fun followCreatedView() {
        scenarioVariables.response = runBlocking {
            client.put("/api/views/${scenarioVariables.viewId}/follow") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    @When("they unfollow the created view")
    fun unfollowCreatedView() {
        scenarioVariables.response = runBlocking {
            client.delete("/api/views/${scenarioVariables.viewId}/follow") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    @When("they invite someone to the created view")
    fun inviteToCreatedView() {
        scenarioVariables.response = runBlocking {
            client.post("/api/views/${scenarioVariables.viewId}/invitations") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            scenarioVariables.invitationToken =
                Json.parseToJsonElement(body).jsonObject["token"]!!.jsonPrimitive.content
        }
    }

    @When("they accept the invitation")
    fun acceptInvitation() {
        scenarioVariables.response = runBlocking {
            client.post("/api/views/${scenarioVariables.viewId}/invitations/accept") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(AcceptInvitationRequest(scenarioVariables.invitationToken!!))
            }
        }
        if (scenarioVariables.response.status == HttpStatusCode.OK) {
            val body = runBlocking { scenarioVariables.response.bodyAsText() }
            scenarioVariables.operationId = Json.parseToJsonElement(body).jsonObject["id"]!!.jsonPrimitive.content
        }
    }

    @When("they request DELETE {string}")
    fun requestDelete(path: String) {
        scenarioVariables.response = runBlocking {
            client.delete(path) {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    @Then("GET {string} returns {int} view(s)")
    fun getViewsReturnsCount(path: String, expectedCount: Int) {
        val response = runBlocking {
            client.get(path) {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val body = runBlocking { response.bodyAsText() }
        val records = Json.parseToJsonElement(body).jsonObject["records"]!!.jsonArray
        assertEquals(expectedCount, records.size)
    }
}
