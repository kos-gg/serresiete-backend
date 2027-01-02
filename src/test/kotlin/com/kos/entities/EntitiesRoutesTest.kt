package com.kos.entities

import com.kos.common.error.TooManyEntitySyncs
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.common.error.NotFound
import com.kos.common.error.EntityWithoutData
import com.kos.common.error.EntityAlreadySyncing
import com.kos.entities.domain.SearchEntitiesResponse
import com.kos.entities.domain.SearchedWowEntity
import com.kos.entities.domain.SearchedWowForeverEntity
import com.kos.entities.domain.WowForeverSummary
import com.kos.entities.domain.WowSummary
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime
import com.kos.entities.domain.SyncedEntityResponse
import arrow.core.Either
import com.kos.common.error.BadRequest
import com.kos.entities.EntitiesTestHelper.basicWowData
import com.kos.entities.domain.EntitiesExistResponse
import com.kos.entities.domain.EntityDataResponse
import com.kos.entities.domain.GetTrackedEntitiesQuery
import com.kos.entities.domain.GetTrackedEntitiesResponse
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.groups.GroupLookup
import com.kos.entities.groups.WowGuild
import com.kos.entities.domain.WowClassicMode
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import com.kos.views.Game
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

class EntitiesRoutesTest {

    private val entitiesController = mockk<EntitiesController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withEntitiesRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ entitiesRouting(entitiesController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withEntitiesRoutes {
        val response = client.get("/api/entities?game=lol&name=a&tag=b")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { entitiesController.getEntityData(any(), any(), any()) }
    }

    @Test
    fun `get entity builds a normalized wow request from the query params`() = withEntitiesRoutes {
        coEvery {
            entitiesController.getEntityData("user", activities, WowEntityRequest("kakarona", "eu", "zuljin") to Game.WOW)
        } returns Either.Right(EntityDataResponse(null, null))

        val response = client.get("/api/entities?game=wow&name=Kakarona&region=eu&realm=zuljin") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"data":null,"operation":null}""", response.bodyAsText())
    }

    @Test
    fun `get entity builds a lol request from the query params`() = withEntitiesRoutes {
        coEvery {
            entitiesController.getEntityData("user", activities, LolEntityRequest("faker", "kr1") to Game.LOL)
        } returns Either.Right(EntityDataResponse(null, null))

        val response = client.get("/api/entities?game=lol&name=faker&tag=kr1") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `get entity with missing params is a bad request and never reaches the controller`() = withEntitiesRoutes {
        val response = client.get("/api/entities?game=wow&name=kakarona") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.getEntityData(any(), any(), any()) }
    }

    @Test
    fun `get entity with an invalid region is a bad request`() = withEntitiesRoutes {
        val response = client.get("/api/entities?game=wow&name=kakarona&region=mars&realm=zuljin") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.getEntityData(any(), any(), any()) }
    }

    @Test
    fun `get entity of an unknown game is a bad request`() = withEntitiesRoutes {
        val response = client.get("/api/entities?game=tetris&name=a") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `get tracked entities passes the query params to the controller`() = withEntitiesRoutes {
        val expectedQuery = GetTrackedEntitiesQuery(Game.LOL, "fak", page = 1, limit = 20, includeMetadata = true)
        coEvery { entitiesController.getTrackedEntities("user", activities, expectedQuery) } returns
                Either.Right(GetTrackedEntitiesResponse(records = emptyList()))

        val response = client.get("/api/entities/tracked?game=lol&name=fak&page=1&limit=20&include=metadata") {
            bearerAuth(token)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"records":[]}""", response.bodyAsText())
    }

    @Test
    fun `get tracked entities without game is a bad request and never reaches the controller`() = withEntitiesRoutes {
        val response = client.get("/api/entities/tracked") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.getTrackedEntities(any(), any(), any()) }
    }

    @Test
    fun `delete entity parses the game and the id from the path`() = withEntitiesRoutes {
        coEvery { entitiesController.deleteEntity("user", activities, 42L, Game.WOW_CLASSIC) } returns Either.Right(Unit)

        val response = client.delete("/api/entities/wow_classic/42") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `delete entity with a non numeric id is not found`() = withEntitiesRoutes {
        val response = client.delete("/api/entities/wow/abc") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
        coVerify(exactly = 0) { entitiesController.deleteEntity(any(), any(), any(), any()) }
    }

    @Test
    fun `delete entity of an unknown game is a bad request`() = withEntitiesRoutes {
        val response = client.delete("/api/entities/tetris/42") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.deleteEntity(any(), any(), any(), any()) }
    }

    @Test
    fun `exists passes the normalized entities and the game to the controller`() = withEntitiesRoutes {
        coEvery {
            entitiesController.exists("user", activities, listOf(WowEntityRequest("kakarona", "eu", "zuljin")), Game.WOW)
        } returns Either.Right(EntitiesExistResponse(emptyList(), emptyList(), emptyList()))

        val response = client.post("/api/entities/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"entities":[{"type":"wow","name":"Kakarona","region":"eu","realm":"zuljin"}],"game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"exist":[],"nonExisting":[],"unchecked":[]}""", response.bodyAsText())
    }

    @Test
    fun `guild exists passes the normalized guild name to the controller`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "my guild", "eu", "zuljin", Game.WOW)
        } returns Either.Right(GroupLookup.Missing)

        val response = client.post("/api/entities/exists/guild") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"My Guild","region":"eu","realm":"zuljin"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"guild":null,"viewId":null}""", response.bodyAsText())
    }

    @Test
    fun `guild exists responds with the view tracking the guild`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "method", "eu", "twisting-nether", Game.WOW)
        } returns Either.Right(GroupLookup.Tracked(WowGuild("method", "twisting-nether", "eu", 999), "view-1"))

        val response = client.post("/api/entities/exists/guild") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Method","region":"eu","realm":"twisting-nether"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"guild":{"type":"wow","name":"method","realm":"twisting-nether","region":"eu","blizzardId":999},"viewId":"view-1"}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `guild exists passes the wow classic mode to the controller and answers the guild in that mode`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "sanxei guild", "eu", "nightslayer", Game.WOW_CLASSIC, WowClassicMode.ANNIVERSARY)
        } returns Either.Right(GroupLookup.Untracked(WowGuild("sanxei guild", "nightslayer", "eu", 999, WowClassicMode.ANNIVERSARY)))

        val response = client.post("/api/entities/exists/guild") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Sanxei Guild","region":"eu","realm":"nightslayer","game":"WOW_CLASSIC","mode":"ANNIVERSARY"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"guild":{"type":"wow","name":"sanxei guild","realm":"nightslayer","region":"eu","blizzardId":999,"mode":"ANNIVERSARY"},"viewId":null}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `guild exists rejects an unknown mode as a bad request`() = withEntitiesRoutes {
        val response = client.post("/api/entities/exists/guild") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Sanxei Guild","region":"eu","realm":"nightslayer","game":"WOW_CLASSIC","mode":"RETAIL_CLASSIC"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `group exists without token is unauthorized and never reaches the controller`() = withEntitiesRoutes {
        val response = client.post("/api/entities/groups/exists") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Method","region":"eu","realm":"twisting-nether","game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { entitiesController.groupExists(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `group exists passes the normalized group name to the controller and answers a missing group`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "my guild", "eu", "zuljin", Game.WOW)
        } returns Either.Right(GroupLookup.Missing)

        val response = client.post("/api/entities/groups/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"My Guild","region":"eu","realm":"zuljin","game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"group":null,"viewId":null}""", response.bodyAsText())
    }

    @Test
    fun `group exists responds with the group and the view tracking it`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "method", "eu", "twisting-nether", Game.WOW)
        } returns Either.Right(GroupLookup.Tracked(WowGuild("method", "twisting-nether", "eu", 999), "view-1"))

        val response = client.post("/api/entities/groups/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Method","region":"eu","realm":"twisting-nether","game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"group":{"type":"wow","name":"method","realm":"twisting-nether","region":"eu","blizzardId":999},"viewId":"view-1"}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `group exists passes the wow classic mode and answers an untracked group in that mode`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "sanxei guild", "eu", "nightslayer", Game.WOW_CLASSIC, WowClassicMode.ERA)
        } returns Either.Right(GroupLookup.Untracked(WowGuild("sanxei guild", "nightslayer", "eu", 999, WowClassicMode.ERA)))

        val response = client.post("/api/entities/groups/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Sanxei Guild","region":"eu","realm":"nightslayer","game":"WOW_CLASSIC","mode":"ERA"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"group":{"type":"wow","name":"sanxei guild","realm":"nightslayer","region":"eu","blizzardId":999,"mode":"ERA"},"viewId":null}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `group exists answers the controller's error as a problem`() = withEntitiesRoutes {
        coEvery {
            entitiesController.groupExists("user", activities, "method", "eu", null, Game.WOW)
        } returns Either.Left(BadRequest("Realm is required to check a wow guild"))

        val response = client.post("/api/entities/groups/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Method","region":"eu","game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `group exists without game is a bad request and never reaches the controller`() = withEntitiesRoutes {
        val response = client.post("/api/entities/groups/exists") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Method","region":"eu","realm":"twisting-nether"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.groupExists(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `the data of an entity is answered with its type and the date of its last sync`() = withEntitiesRoutes {
        coEvery {
            entitiesController.getLatestData("user", activities, WowEntityRequest("kakarona", "eu", "zuljin"), Game.WOW)
        } returns Either.Right(SyncedEntityResponse(basicWowData, OffsetDateTime.parse("2026-12-31T10:00:00Z")))

        val response =
            client.get("/api/entities/data?game=wow&name=Kakarona&region=eu&realm=zuljin") { bearerAuth(token) }

        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("wow", body.getValue("data").jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("2026-12-31T10:00Z", body.getValue("lastSyncedAt").jsonPrimitive.content)
    }

    @Test
    fun `the data of an entity with missing params is a bad request`() = withEntitiesRoutes {
        val response = client.get("/api/entities/data?game=wow&name=kakarona") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { entitiesController.getLatestData(any(), any(), any(), any()) }
    }

    @Test
    fun `search passes the trimmed name to the controller and answers the matches`() = withEntitiesRoutes {
        coEvery { entitiesController.search("user", activities, "Ka", Game.WOW) } returns
                Either.Right(
                    SearchEntitiesResponse(
                        listOf(
                            SearchedWowEntity("kakarona", "eu", "zuljin", WowSummary("Shaman", 3000.0)),
                            SearchedWowForeverEntity("sanxei", "tarde", "eu", WowForeverSummary("Mage", 59, "PvP")),
                            SearchedWowEntity("kakaron", "eu", "zuljin", null)
                        )
                    )
                )

        val response = client.get("/api/entities/search?game=wow&name=%20Ka%20") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"records":[""" +
                    """{"type":"wow","name":"kakarona","region":"eu","realm":"zuljin",""" +
                    """"summary":{"class":"Shaman","score":3000.0}},""" +
                    """{"type":"wow_forever","name":"sanxei","surname":"tarde","region":"eu",""" +
                    """"summary":{"characterClass":"Mage","level":59,"ruleset":"PvP"}},""" +
                    """{"type":"wow","name":"kakaron","region":"eu","realm":"zuljin","summary":null}]}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `search without a name or a known game is a bad request`() = withEntitiesRoutes {
        listOf("game=wow", "game=tetris&name=ka", "name=ka").forEach { query ->
            val response = client.get("/api/entities/search?$query") { bearerAuth(token) }

            assertEquals(HttpStatusCode.BadRequest, response.status, query)
        }
        coVerify(exactly = 0) { entitiesController.search(any(), any(), any(), any()) }
    }

    @Test
    fun `sync passes the normalized entity to the controller and answers its fresh data`() = withEntitiesRoutes {
        coEvery {
            entitiesController.sync("user", activities, WowEntityRequest("kakarona", "eu", "zuljin"), Game.WOW)
        } returns Either.Right(SyncedEntityResponse(basicWowData, OffsetDateTime.parse("2026-12-31T10:00:00Z")))

        val response = postSync("Kakarona")

        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(setOf("data", "lastSyncedAt"), body.keys)
    }

    @Test
    fun `every way a sync can fail has its own status and code`() = withEntitiesRoutes {
        listOf(
            EntityAlreadySyncing to (HttpStatusCode.Conflict to "ENTITY_ALREADY_SYNCING"),
            TooManyEntitySyncs to (HttpStatusCode.ServiceUnavailable to "TOO_MANY_ENTITY_SYNCS"),
            ThirdPartyUnavailable to (HttpStatusCode.ServiceUnavailable to "THIRD_PARTY_UNAVAILABLE"),
            NotFound("kakarona") to (HttpStatusCode.NotFound to "NOT_FOUND"),
            EntityWithoutData("kakarona") to (HttpStatusCode.NotFound to "ENTITY_WITHOUT_DATA")
        ).forEach { (error, expected) ->
            coEvery { entitiesController.sync(any(), any(), any(), any()) } returns Either.Left(error)

            val response = postSync("kakarona")

            val code = Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("code").jsonPrimitive.content
            assertEquals(expected, response.status to code)
        }
    }

    private suspend fun ApplicationTestBuilder.postSync(name: String): HttpResponse =
        client.post("/api/entities/sync") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"game":"WOW","entity":{"type":"wow","name":"$name","region":"eu","realm":"zuljin"}}""")
        }
}
