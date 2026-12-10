package com.kos.entities

import arrow.core.Either
import com.kos.entities.domain.EntitiesExistResponse
import com.kos.entities.domain.EntityDataResponse
import com.kos.entities.domain.GetTrackedEntitiesQuery
import com.kos.entities.domain.GetTrackedEntitiesResponse
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.groups.GuildExistsResponse
import com.kos.entities.groups.WowGuild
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
            entitiesController.guildExists("user", activities, "my guild", "eu", "zuljin", Game.WOW)
        } returns Either.Right(GuildExistsResponse(null, null))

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
            entitiesController.guildExists("user", activities, "method", "eu", "twisting-nether", Game.WOW)
        } returns Either.Right(GuildExistsResponse(WowGuild("method", "twisting-nether", "eu", 999), "view-1"))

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
}
