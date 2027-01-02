package acceptance.steps

import acceptance.*
import com.kos.datacache.DataCache
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.entities.domain.LolEnrichedEntityRequest
import com.kos.entities.domain.Entity
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.repository.EntitiesDatabaseRepository
import com.kos.eventsourcing.events.RequestToBeSynced
import com.kos.eventsourcing.events.repository.EventStoreDatabase
import com.kos.views.Game
import com.kos.views.repository.ViewsDatabaseRepository
import io.cucumber.datatable.DataTable
import io.cucumber.java.en.And
import io.cucumber.java.en.Given
import io.cucumber.java.en.When
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EntitiesSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val db = SharedInfrastructure.db

    @Given("a {string} entity {string} on realm {string} region {string} exists with cached data {string}")
    fun entityExistsWithCachedData(game: String, name: String, realm: String, region: String, jsonFile: String) {
        val resolvedGame = game.toGame()
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val dataCacheRepo = DataCacheDatabaseRepository(db)

        val entity = runBlocking {
            entitiesRepo.insert(listOf(storedWowEntityRequest(resolvedGame, name, realm, region)), resolvedGame)
        }.first()

        val data = javaClass.getResourceAsStream("/acceptance/files/entity/$jsonFile.json")!!
            .bufferedReader()
            .readText()

        runBlocking {
            dataCacheRepo.insert(listOf(DataCache(entity.id, data, OffsetDateTime.now(), resolvedGame)))
        }
    }

    @Given("a WOW_CLASSIC entity {string} on realm {string} region {string} in mode {string} exists with cached data {string}")
    fun wowClassicEntityExistsWithCachedData(name: String, realm: String, region: String, mode: String, jsonFile: String) {
        val entity = runBlocking {
            EntitiesDatabaseRepository(db).insert(
                listOf(wowClassicEntityRequest(name, realm, region, WowClassicMode.valueOf(mode)).copy(blizzardId = mockedClassicCharacterId(name))),
                Game.WOW_CLASSIC
            )
        }.first()
        val data = javaClass.getResourceAsStream("/acceptance/files/entity/$jsonFile.json")!!
            .bufferedReader()
            .readText()
        runBlocking {
            DataCacheDatabaseRepository(db).insert(listOf(DataCache(entity.id, data, OffsetDateTime.now(), Game.WOW_CLASSIC)))
        }
    }

    @Given("a {string} entity {string} on realm {string} region {string} exists in the database")
    fun entityExistsWithoutCachedData(game: String, name: String, realm: String, region: String) {
        val resolvedGame = game.toGame()
        val entitiesRepo = EntitiesDatabaseRepository(db)
        runBlocking {
            entitiesRepo.insert(listOf(storedWowEntityRequest(resolvedGame, name, realm, region)), resolvedGame)
        }
    }

    @Given("a LOL entity {string} with tag {string} exists in the database")
    fun lolEntityExists(name: String, tag: String) {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        runBlocking {
            entitiesRepo.insert(
                listOf(
                    LolEnrichedEntityRequest(
                        name,
                        tag,
                        "test-puuid-${name.replace(" ", "-")}",
                        0,
                        0
                    )
                ), Game.LOL
            )
        }
    }

    @Given("a WOW_FOREVER entity {string} with surname {string} region {string} exists in the database")
    fun wowForeverEntityExists(name: String, surname: String, region: String) {
        insertWowForeverEntity(name, surname, region)
    }

    @Given("a WOW_FOREVER entity {string} with surname {string} region {string} exists with cached data {string}")
    fun wowForeverEntityExistsWithCachedData(name: String, surname: String, region: String, jsonFile: String) {
        val entity = insertWowForeverEntity(name, surname, region)
        val data = javaClass.getResourceAsStream("/acceptance/files/entity/$jsonFile.json")!!
            .bufferedReader()
            .readText()

        runBlocking {
            DataCacheDatabaseRepository(db)
                .insert(listOf(DataCache(entity.id, data, OffsetDateTime.now(), Game.WOW_FOREVER)))
        }
    }

    private fun insertWowForeverEntity(name: String, surname: String, region: String): Entity =
        runBlocking {
            EntitiesDatabaseRepository(db).insert(
                listOf(WowForeverEntityRequest(name, surname, region, blizzardId = 1)),
                Game.WOW_FOREVER
            )
        }.first()

    @Given("a {string} entity already exists in the database")
    fun anEntityAlreadyExistsInTheDatabase(game: String) {
        val resolvedGame = game.toGame()
        val row = existingEntityRow(resolvedGame)
        when (resolvedGame) {
            Game.WOW, Game.WOW_CLASSIC -> entityExistsWithoutCachedData(
                game, row.getValue("name"), row.getValue("realm"), row.getValue("region")
            )

            Game.LOL -> lolEntityExists(row.getValue("name"), row.getValue("tag"))
            Game.WOW_FOREVER -> wowForeverEntityExists(row.getValue("name"), row.getValue("surname"), row.getValue("region"))
        }
    }

    @And("the resolved entities for the {string} view are persisted in the database")
    fun resolvedEntitiesArePersisted(game: String) {
        val resolvedGame = game.toGame()
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val expectedRows = listOf(existingEntityRow(resolvedGame), newEntityRow(resolvedGame))
        runBlocking {
            expectedRows.forEach { row ->
                val entity = entitiesRepo.get(resolvedGame.entityRequest(row), resolvedGame)
                assertNotNull(entity, "Expected entity $row to be resolved and persisted for game $game")
            }
        }
    }

    @Given("a LOL entity {string} with tag {string} exists with cached data {string}")
    fun lolEntityExistsWithCachedData(name: String, tag: String, jsonFile: String) {
        val entitiesRepo = EntitiesDatabaseRepository(db)
        val dataCacheRepo = DataCacheDatabaseRepository(db)

        val entity = runBlocking {
            entitiesRepo.insert(
                listOf(
                    LolEnrichedEntityRequest(
                        name,
                        tag,
                        "test-puuid-${name.replace(" ", "-")}",
                        0,
                        0
                    )
                ), Game.LOL
            )
        }.first()

        val data = javaClass.getResourceAsStream("/acceptance/files/entity/$jsonFile.json")!!
            .bufferedReader()
            .readText()

        runBlocking {
            dataCacheRepo.insert(listOf(DataCache(entity.id, data, OffsetDateTime.now(), Game.LOL)))
        }
    }

    @When("they search for a {string} entity {string} on realm {string} region {string}")
    fun searchEntity(game: String, name: String, realm: String, region: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", game.lowercase())
                parameter("name", name)
                parameter("realm", realm)
                parameter("region", region)
            }
        }
    }

    @When("they sync the WOW_FOREVER entity {string} with surname {string} region {string}")
    fun syncWowForeverEntity(name: String, surname: String, region: String) {
        val requestBody = buildJsonObject {
            put("game", Game.WOW_FOREVER.name)
            putJsonObject("entity") {
                put("type", "wow_forever")
                put("name", name)
                put("surname", surname)
                put("region", region)
            }
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/sync") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they sync the WOW entity {string} on realm {string} region {string}")
    fun syncWowEntity(name: String, realm: String, region: String) {
        val requestBody = buildJsonObject {
            put("game", Game.WOW.name)
            putJsonObject("entity") {
                put("type", "wow")
                put("name", name)
                put("realm", realm)
                put("region", region)
            }
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/sync") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they ask for the saved data of the WOW entity {string} on realm {string} region {string}")
    fun getSavedData(name: String, realm: String, region: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities/data") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", Game.WOW.toString())
                parameter("name", name)
                parameter("realm", realm)
                parameter("region", region)
            }
        }
    }

    @When("they look up {word} entities starting with {string}")
    fun lookUpEntities(game: String, name: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities/search") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", Game.valueOf(game).toString())
                parameter("name", name)
            }
        }
    }

    @And("the entities found are {string}")
    fun entitiesFoundAre(names: String) {
        assertEquals(
            names.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            trackedRecords().map { it.jsonObject["name"]!!.jsonPrimitive.content }
        )
    }

    @And("every entity found has a summary with {string}")
    fun entitiesFoundHaveSummary(fields: String) {
        trackedRecords().forEach {
            assertEquals(fields.split(",").map { field -> field.trim() }.toSet(), it.jsonObject["summary"]!!.jsonObject.keys)
        }
    }

    @When("they search for a WOW_CLASSIC entity {string} on realm {string} region {string} in mode {string}")
    fun searchWowClassicEntity(name: String, realm: String, region: String, mode: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", Game.WOW_CLASSIC.toString())
                parameter("name", name)
                parameter("realm", realm)
                parameter("region", region)
                parameter("mode", mode)
            }
        }
    }

    @When("they search for a WOW_FOREVER entity {string} with surname {string} region {string}")
    fun searchWowForeverEntity(name: String, surname: String, region: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", Game.WOW_FOREVER.toString())
                parameter("name", name)
                parameter("surname", surname)
                parameter("region", region)
            }
        }
    }

    @When("they search for a {string} entity {string} with tag {string}")
    fun searchLolEntity(game: String, name: String, tag: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities") {
                scenarioVariables.token?.let { bearerAuth(it) }
                parameter("game", game.lowercase())
                parameter("name", name)
                parameter("tag", tag)
            }
        }
    }

    @When("they check existence of {string} entities:")
    fun checkEntitiesExist(game: String, dataTable: DataTable) {
        val resolvedGame = game.toGame()
        val entities = dataTable.asMaps(String::class.java, String::class.java).map { row ->
            resolvedGame.entityRequestJson(row)
        }
        val requestBody = buildJsonObject {
            put("entities", JsonArray(entities))
            put("game", resolvedGame.name)
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/exists") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they check existence of guild {string} on realm {string} region {string}")
    fun checkGuildExists(name: String, realm: String, region: String) {
        val requestBody = buildJsonObject {
            put("name", name)
            put("realm", realm)
            put("region", region)
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/exists/guild") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they check existence of WOW_FOREVER guild {string} region {string}")
    fun checkWowForeverGuildExists(name: String, region: String) {
        val requestBody = buildJsonObject {
            put("name", name)
            put("region", region)
            put("game", Game.WOW_FOREVER.name)
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/exists/guild") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they check existence of WOW group {string} on realm {string} region {string}")
    fun checkWowGroupExists(name: String, realm: String, region: String) {
        val requestBody = buildJsonObject {
            put("name", name)
            put("realm", realm)
            put("region", region)
            put("game", Game.WOW.name)
        }
        scenarioVariables.response = runBlocking {
            client.post("/api/entities/groups/exists") {
                contentType(ContentType.Application.Json)
                scenarioVariables.token?.let { bearerAuth(it) }
                setBody(requestBody.toString())
            }
        }
    }

    @When("they list tracked entities with query {string}")
    fun listTrackedEntities(query: String) {
        scenarioVariables.response = runBlocking {
            client.get("/api/entities/tracked?$query") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    @Given("the {string} entity {string} is used by a view")
    fun entityIsUsedByAView(game: String, name: String) {
        val resolvedGame = game.toGame()
        runBlocking {
            ViewsDatabaseRepository(db).create(
                UUID.randomUUID().toString(),
                "My View",
                "sanxei",
                listOf(storedEntityId(resolvedGame, name) to null),
                resolvedGame,
                false,
                null
            )
        }
    }

    @When("they delete the {string} entity {string}")
    fun deleteEntity(game: String, name: String) {
        val resolvedGame = game.toGame()
        val id = storedEntityId(resolvedGame, name)
        scenarioVariables.response = runBlocking {
            client.delete("/api/entities/$resolvedGame/$id") {
                scenarioVariables.token?.let { bearerAuth(it) }
            }
        }
    }

    private fun storedEntityId(game: Game, name: String): Long =
        runBlocking { EntitiesDatabaseRepository(db).get(game) }.first { it.name.equals(name, ignoreCase = true) }.id

    @And("the tracked entities are {string}")
    fun trackedEntitiesAre(names: String) {
        val records = trackedRecords()
        assertEquals(
            names.split(",").map { it.trim() },
            records.map { it.jsonObject["entity"]!!.jsonObject["name"]!!.jsonPrimitive.content }
        )
    }

    @And("the tracked entity {string} has no lastCachedAt")
    fun trackedEntityHasNoLastCachedAt(name: String) {
        assertNull(trackedRecord(name)["lastCachedAt"])
    }

    @And("the tracked entity {string} has a lastCachedAt")
    fun trackedEntityHasLastCachedAt(name: String) {
        assertNotNull(trackedRecord(name)["lastCachedAt"])
    }

    @And("the tracked entities total count is {int}")
    fun trackedEntitiesTotalCountIs(totalCount: Int) {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val metadata = Json.parseToJsonElement(body).jsonObject["metadata"]!!.jsonObject
        assertEquals(totalCount, metadata["totalCount"]!!.jsonPrimitive.int)
    }

    @And("the response error code is {string}")
    fun responseErrorCodeIs(code: String) {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        assertEquals(code, Json.parseToJsonElement(body).jsonObject["code"]!!.jsonPrimitive.content)
    }

    private fun trackedRecords(): JsonArray {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        return Json.parseToJsonElement(body).jsonObject["records"]!!.jsonArray
    }

    private fun trackedRecord(name: String): JsonObject =
        trackedRecords().map { it.jsonObject }
            .first { it["entity"]!!.jsonObject["name"]!!.jsonPrimitive.content == name }

    @And("the guild exists in the response")
    fun guildExistsInResponse() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val guild = Json.parseToJsonElement(body).jsonObject["guild"]
        assertNotNull(guild?.takeIf { it.toString() != "null" }, "Expected guild to be present in the response")
    }

    @And("the group exists in the response")
    fun groupExistsInResponse() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val group = Json.parseToJsonElement(body).jsonObject["group"]
        assertNotNull(group?.takeIf { it.toString() != "null" }, "Expected group to be present in the response")
    }

    @And("{string} is in the {string} bucket")
    fun entityIsInBucket(name: String, bucket: String) {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val json = Json.parseToJsonElement(body).jsonObject
        val names = json[bucket]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertTrue(names.contains(name), "Expected \"$name\" to be in the \"$bucket\" bucket, got $names")
    }

    @And("the response data is null")
    fun responseDataIsNull() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val data = Json.parseToJsonElement(body).jsonObject["data"]
        assertNull(data?.takeIf { it.toString() != "null" })
    }

    @And("the response data is a valid WOW entity")
    fun responseDataIsValidWowEntity() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val dataElement = Json.parseToJsonElement(body).jsonObject["data"]
        assertNotNull(dataElement?.takeIf { it.toString() != "null" }, "Expected response data to be present")
        val data = dataElement.jsonObject
        assertEquals("wow", data["type"]!!.jsonPrimitive.content)
        assertNotNull(data["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() })
        assertNotNull(data["score"])
        assertNotNull(data["mythicPlusRanks"])
    }

    @And("the response data is a valid WOW_FOREVER entity")
    fun responseDataIsValidWowForeverEntity() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val dataElement = Json.parseToJsonElement(body).jsonObject["data"]
        assertNotNull(dataElement?.takeIf { it.toString() != "null" }, "Expected response data to be present")
        val data = dataElement.jsonObject
        assertEquals("wow_forever", data["type"]!!.jsonPrimitive.content)
        assertNotNull(data["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() })
        assertNotNull(data["surname"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() })
        assertNotNull(data["level"])
    }

    @And("the response data is a valid LOL entity")
    fun responseDataIsValidLolEntity() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val dataElement = Json.parseToJsonElement(body).jsonObject["data"]
        assertNotNull(dataElement?.takeIf { it.toString() != "null" }, "Expected response data to be present")
        val data = dataElement.jsonObject
        assertEquals("lol", data["type"]!!.jsonPrimitive.content)
        assertNotNull(data["summonerName"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() })
        assertNotNull(data["summonerTag"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() })
        assertNotNull(data["leagues"])
    }

    @And("the response contains an operation")
    fun responseContainsOperation() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val operation = Json.parseToJsonElement(body).jsonObject["operation"]
        assertNotNull(operation?.takeIf { it.toString() != "null" })
    }

    @And("the operation is null")
    fun operationIsNull() {
        val body = runBlocking { scenarioVariables.response.bodyAsText() }
        val operation = Json.parseToJsonElement(body).jsonObject["operation"]
        assertNull(operation?.takeIf { it.toString() != "null" })
    }

    @And("a sync event exists for WOW_FOREVER entity {string} with surname {string} region {string}")
    fun syncEventExistsForWowForeverEntity(name: String, surname: String, region: String) {
        runBlocking {
            val events = EventStoreDatabase(db).state()
            assertTrue(
                events.any { eventWithVersion ->
                    val data = eventWithVersion.event.eventData
                    data is RequestToBeSynced &&
                            data.game == Game.WOW_FOREVER &&
                            data.request == WowForeverEntityRequest(name, surname, region)
                },
                "Expected a sync event for WOW_FOREVER entity $name $surname on $region but none found"
            )
        }
    }

    @And("a sync event exists for WOW_CLASSIC entity {string} on realm {string} region {string} in mode {string}")
    fun syncEventExistsForWowClassicEntity(name: String, realm: String, region: String, mode: String) {
        val expected = wowClassicEntityRequest(name, realm, region, WowClassicMode.valueOf(mode))
        runBlocking {
            assertTrue(
                EventStoreDatabase(db).state().any { eventWithVersion ->
                    val data = eventWithVersion.event.eventData
                    data is RequestToBeSynced && data.game == Game.WOW_CLASSIC && data.request == expected
                },
                "Expected a sync event for WOW_CLASSIC entity $expected but none found"
            )
        }
    }

    @And("a sync event exists for {string} entity {string} on realm {string} region {string}")
    fun syncEventExistsForEntity(game: String, name: String, realm: String, region: String) {
        val eventStore = EventStoreDatabase(db)
        val resolvedGame = game.toGame()
        runBlocking {
            val events = eventStore.state()
            assertTrue(
                events.any { eventWithVersion ->
                    val data = eventWithVersion.event.eventData
                    data is RequestToBeSynced &&
                            data.game == resolvedGame &&
                            (data.request as? WowEntityRequest)?.let {
                                it.name == name && it.realm == realm && it.region == region
                            } == true
                },
                "Expected a sync event for $game entity $name on $realm/$region but none found"
            )
        }
    }
}
