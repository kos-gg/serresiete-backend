package com.kos.entities

import com.kos.entities.domain.SearchEntitiesResponse
import com.kos.entities.domain.SearchedWowEntity
import com.kos.entities.domain.SearchedWowForeverEntity
import com.kos.entities.domain.WowSummary
import com.kos.entities.domain.SyncedEntityResponse
import com.kos.datacache.CachedData
import arrow.core.Either
import com.kos.common.error.BadRequest
import com.kos.entities.groups.GroupLookup
import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.activities.Activities
import com.kos.common.error.MissingMode
import com.kos.common.error.EntitiesDoNotMatchGame
import com.kos.common.error.EntityAlreadySyncing
import com.kos.common.error.EntityInUse
import com.kos.common.error.InvalidRegion
import com.kos.common.error.MissingSurname
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound
import com.kos.common.error.toProblem
import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntity2
import com.kos.entities.EntitiesTestHelper.basicWowData
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity2
import com.kos.entities.EntitiesTestHelper.basicWowForeverRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.domain.EntitiesExistResponse
import com.kos.entities.domain.GetTrackedEntitiesQuery
import com.kos.entities.domain.GetTrackedEntitiesResponse
import com.kos.entities.domain.TrackedEntitiesMetadata
import com.kos.entities.domain.TrackedEntity
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.Game
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mockito.Mockito.*
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EntitiesControllerTest {
    private val dataCacheService = mock(DataCacheService::class.java)
    private val entitiesService = mock(EntitiesService::class.java)
    private val groupsService = mock(GroupsService::class.java)
    private val entitySyncService = mock(EntitySyncService::class.java)
    private val controller = EntitiesController(dataCacheService, entitiesService, groupsService, entitySyncService)

    @Test
    fun `exists returns not authorized for an anonymous client`() {
        runBlocking {
            val result =
                controller.exists(null, setOf(Activities.checkEntitiesExist), listOf(basicWowRequest), Game.WOW)
            assertEquals(Either.Left(NotAuthorized), result)
        }
    }

    @Test
    fun `exists returns not enough permissions when the client lacks the activity`() {
        runBlocking {
            val result = controller.exists("client", setOf(), listOf(basicWowRequest), Game.WOW)
            assertEquals(Either.Left(NotEnoughPermissions("client")), result)
        }
    }

    @Test
    fun `exists rejects entities of another game without calling the service`() {
        runBlocking {
            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                listOf(basicWowRequest),
                Game.LOL
            )

            assertEquals(Either.Left(EntitiesDoNotMatchGame), result)
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `exists rejects entities outside the blizzard regions without calling the service`() {
        runBlocking {
            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                listOf(basicWowRequest.copy(region = "attacker.com#")),
                Game.WOW
            )

            assertEquals(Either.Left(InvalidRegion), result)
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `searching an entity outside the blizzard regions is a bad request`() {
        val result = parametersToEntityRequest(
            parametersOf(
                "game" to listOf("wow_forever"),
                "name" to listOf("sanxei"),
                "surname" to listOf("tarde"),
                "region" to listOf("attacker.com#")
            )
        )

        assertTrue(result.isLeft())
    }

    @Test
    fun `searching an entity normalizes its name to lowercase`() {
        val result = parametersToEntityRequest(
            parametersOf(
                "game" to listOf("wow_forever"),
                "name" to listOf("SIEMPRE"),
                "surname" to listOf("tardE"),
                "region" to listOf("eu")
            )
        )

        assertEquals(Either.Right(WowForeverEntityRequest("siempre", "tarde", "eu") to Game.WOW_FOREVER), result)
    }

    @Test
    fun `searching an entity accepts a blizzard region regardless of case`() {
        val result = parametersToEntityRequest(
            parametersOf(
                "game" to listOf("wow"),
                "name" to listOf("sanxei"),
                "realm" to listOf("zuljin"),
                "region" to listOf("EU")
            )
        )

        assertTrue(result.isRight())
    }

    @Test
    fun `exists rejects wow classic entities without a classic mode without calling the service`() {
        runBlocking {
            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                listOf(basicWowRequest.copy(mode = WowClassicMode.ERA), basicWowRequest),
                Game.WOW_CLASSIC
            )

            assertEquals(Either.Left(MissingMode), result)
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `exists checks each wow classic entity in its own mode`() {
        runBlocking {
            val response = EntitiesExistResponse(listOf(basicWowRequest.toResponse()), listOf(), listOf())
            val entities = listOf(basicWowRequest.copy(mode = WowClassicMode.ANNIVERSARY), basicWowRequest.copy(mode = WowClassicMode.ERA))
            `when`(entitiesService.exists(entities, Game.WOW_CLASSIC)).thenReturn(response)

            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                entities,
                Game.WOW_CLASSIC
            )

            assertEquals(Either.Right(response), result)
        }
    }

    @Test
    fun `searching a wow classic entity carries its mode`() {
        val result = parametersToEntityRequest(
            parametersOf(
                "game" to listOf("wow_classic"),
                "name" to listOf("Kakarona"),
                "realm" to listOf("zuljin"),
                "region" to listOf("eu"),
                "mode" to listOf("ERA_HARDCORE")
            )
        )

        assertEquals(
            Either.Right(WowEntityRequest("kakarona", "eu", "zuljin", mode = WowClassicMode.ERA_HARDCORE) to Game.WOW_CLASSIC),
            result
        )
    }

    @Test
    fun `searching a wow classic entity without a valid mode is a bad request`() {
        listOf(listOf(), listOf("hardcore")).forEach { mode ->
            val result = parametersToEntityRequest(
                parametersOf(
                    "game" to listOf("wow_classic"),
                    "name" to listOf("kakarona"),
                    "realm" to listOf("zuljin"),
                    "region" to listOf("eu"),
                    "mode" to mode
                )
            )

            assertTrue(result.isLeft())
        }
    }

    @Test
    fun `exists delegates to the service and returns its result`() {
        runBlocking {
            val response = EntitiesExistResponse(
                exist = listOf(basicWowRequest.toResponse()),
                nonExisting = listOf(),
                unchecked = listOf()
            )
            `when`(entitiesService.exists(listOf(basicWowRequest), Game.WOW))
                .thenReturn(response)

            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                listOf(basicWowRequest),
                Game.WOW
            )

            assertEquals(Either.Right(response), result)
        }
    }

    private val trackedQuery = GetTrackedEntitiesQuery(Game.WOW, null, null, null, false)

    @Test
    fun `getTrackedEntities returns not authorized for an anonymous client`() {
        runBlocking {
            val result = controller.getTrackedEntities(null, setOf(Activities.getAnyEntities), trackedQuery)
            assertEquals(Either.Left(NotAuthorized), result)
        }
    }

    @Test
    fun `getTrackedEntities returns not enough permissions when the client lacks the activity`() {
        runBlocking {
            val result = controller.getTrackedEntities("client", setOf(Activities.searchEntity), trackedQuery)
            assertEquals(Either.Left(NotEnoughPermissions("client")), result)
            assertEquals(HttpStatusCode.Forbidden.value, result.leftOrNull()?.toProblem()?.status)
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `getTrackedEntities delegates to the service and returns its result`() {
        runBlocking {
            val response = GetTrackedEntitiesResponse(null, listOf(TrackedEntity(basicWowEntity, null, 0)))
            `when`(entitiesService.getTracked(trackedQuery)).thenReturn(response)

            val result = controller.getTrackedEntities("client", setOf(Activities.getAnyEntities), trackedQuery)

            assertEquals(Either.Right(response), result)
        }
    }

    @Test
    fun `tracked entities query params are parsed`() {
        val result = parametersToTrackedEntitiesQuery(
            parametersOf(
                "game" to listOf("wow_forever"),
                "name" to listOf("Sanx"),
                "page" to listOf("2"),
                "limit" to listOf("10"),
                "include" to listOf("metadata")
            )
        )

        assertEquals(Either.Right(GetTrackedEntitiesQuery(Game.WOW_FOREVER, "Sanx", 2, 10, true)), result)
    }

    @Test
    fun `tracked entities without optional query params returns everything without metadata`() {
        val result = parametersToTrackedEntitiesQuery(parametersOf("game" to listOf("lol")))

        assertEquals(Either.Right(GetTrackedEntitiesQuery(Game.LOL, null, null, null, false)), result)
    }

    @Test
    fun `tracked entities without game is an invalid query param`() {
        val problem = parametersToTrackedEntitiesQuery(parametersOf()).leftOrNull()?.toProblem()

        assertEquals(HttpStatusCode.BadRequest.value, problem?.status)
        assertEquals("INVALID_QUERY_PARAMETER", problem?.code)
        assertEquals("invalid query param[game]: null\nallowed values: [wow, lol, wow_classic, wow_forever]", problem?.detail)
    }

    @Test
    fun `tracked entities with an unknown game is an invalid query param`() {
        val problem = parametersToTrackedEntitiesQuery(parametersOf("game" to listOf("WOW"))).leftOrNull()?.toProblem()

        assertEquals("INVALID_QUERY_PARAMETER", problem?.code)
        assertEquals("invalid query param[game]: WOW\nallowed values: [wow, lol, wow_classic, wow_forever]", problem?.detail)
    }

    @Test
    fun `tracked entities with a non positive limit is an invalid query param`() {
        val problem = parametersToTrackedEntitiesQuery(
            parametersOf("game" to listOf("wow"), "limit" to listOf("0"))
        ).leftOrNull()?.toProblem()

        assertEquals("invalid query param[limit]: 0\nallowed values: [a positive integer]", problem?.detail)
    }

    @Test
    fun `tracked entities omit lastCachedAt when never cached and metadata when not requested`() {
        val json = Json { classDiscriminator = "type" }
        val response = GetTrackedEntitiesResponse(
            null,
            listOf(
                TrackedEntity(basicWowEntity, null, 0),
                TrackedEntity(basicWowEntity2, OffsetDateTime.parse("2026-11-29T10:00:00Z"), 2)
            )
        )

        assertEquals(
            """{"records":[""" +
                    """{"entity":{"type":"wow","id":1,"name":"kakarona","region":"eu","realm":"zuljin","blizzardId":12345},"views":0},""" +
                    """{"entity":{"type":"wow","id":2,"name":"layser","region":"eu","realm":"zuljin","blizzardId":67890},"lastCachedAt":"2026-11-29T10:00Z","views":2}""" +
                    """]}""",
            json.encodeToString(response)
        )
        assertEquals(
            """{"metadata":{"totalCount":5},"records":[]}""",
            json.encodeToString(GetTrackedEntitiesResponse(TrackedEntitiesMetadata(5), listOf()))
        )
    }

    @Test
    fun `exists rejects a wow forever character without surname without calling the service`() {
        runBlocking {
            val result = controller.exists(
                "client",
                setOf(Activities.checkEntitiesExist),
                listOf(WowForeverEntityRequest(name = "sanxei", region = "eu")),
                Game.WOW_FOREVER
            )

            assertEquals(Either.Left(MissingSurname), result)
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `deleteEntity returns not authorized for an anonymous client`() {
        runBlocking {
            val result = controller.deleteEntity(null, setOf(Activities.deleteAnyEntity), 1, Game.WOW)
            assertEquals(Either.Left(NotAuthorized), result)
            assertEquals(HttpStatusCode.Unauthorized.value, result.leftOrNull()?.toProblem()?.status)
        }
    }

    @Test
    fun `deleteEntity returns not enough permissions when the client lacks the activity`() {
        runBlocking {
            val result = controller.deleteEntity("client", setOf(Activities.getAnyEntities), 1, Game.WOW)
            assertEquals(Either.Left(NotEnoughPermissions("client")), result)
            assertEquals(HttpStatusCode.Forbidden.value, result.leftOrNull()?.toProblem()?.status)
            verifyNoInteractions(entitiesService)
            verifyNoInteractions(dataCacheService)
        }
    }

    @Test
    fun `deleteEntity returns not found when the entity doesn't exist for the game`() {
        runBlocking {
            `when`(entitiesService.get(1, Game.LOL)).thenReturn(null)

            val result = controller.deleteEntity("client", setOf(Activities.deleteAnyEntity), 1, Game.LOL)

            assertEquals(Either.Left(NotFound("1")), result)
            val problem = result.leftOrNull()?.toProblem()
            assertEquals(HttpStatusCode.NotFound.value, problem?.status)
            assertEquals("NOT_FOUND", problem?.code)
            assertEquals("1", problem?.detail)
            verify(entitiesService, never()).delete(1)
            verifyNoInteractions(dataCacheService)
        }
    }

    @Test
    fun `deleteEntity returns entity in use when one view uses the entity`() {
        runBlocking {
            `when`(entitiesService.get(1, Game.WOW)).thenReturn(basicWowEntity)
            `when`(entitiesService.getViewsFromEntity(1, null)).thenReturn(listOf("view"))

            val result = controller.deleteEntity("client", setOf(Activities.deleteAnyEntity), 1, Game.WOW)

            assertEquals(Either.Left(EntityInUse(1)), result)
            val problem = result.leftOrNull()?.toProblem()
            assertEquals(HttpStatusCode.Conflict.value, problem?.status)
            assertEquals("ENTITY_IN_USE", problem?.code)
            assertEquals("Entity is used by views", problem?.title)
            assertEquals("used by 1 view", problem?.detail)
            verify(entitiesService, never()).delete(1)
            verifyNoInteractions(dataCacheService)
        }
    }

    @Test
    fun `deleteEntity returns entity in use when several views use the entity`() {
        runBlocking {
            `when`(entitiesService.get(1, Game.WOW)).thenReturn(basicWowEntity)
            `when`(entitiesService.getViewsFromEntity(1, null)).thenReturn(listOf("view", "other view"))

            val result = controller.deleteEntity("client", setOf(Activities.deleteAnyEntity), 1, Game.WOW)

            assertEquals("used by 2 views", result.leftOrNull()?.toProblem()?.detail)
            verify(entitiesService, never()).delete(1)
            verifyNoInteractions(dataCacheService)
        }
    }

    @Test
    fun `deleteEntity deletes the entity and its cached data of that game`() {
        runBlocking {
            val dataCacheRepository = DataCacheInMemoryRepository()
            val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository).withState(
                EntitiesState(listOf(basicWowEntity, basicWowEntity2), listOf(), listOf(basicLolEntity2.copy(id = 3)))
            )
            val entityCache = DataCache(1, "{}", OffsetDateTime.now(), Game.WOW)
            val otherGameCache = entityCache.copy(game = Game.WOW_CLASSIC)
            val otherEntityCache = entityCache.copy(entityId = 2)
            dataCacheRepository.withState(listOf(entityCache, otherGameCache, otherEntityCache))
            val controller = EntitiesController(
                DataCacheService(dataCacheRepository),
                EntitiesService(entitiesRepository, mock(), mock(), mock(), mock()),
                mock(),
                mock()
            )

            val result = controller.deleteEntity("client", setOf(Activities.deleteAnyEntity), 1, Game.WOW)

            assertEquals(Either.Right(Unit), result)
            assertEquals(
                EntitiesState(listOf(basicWowEntity2), listOf(), listOf(basicLolEntity2.copy(id = 3))),
                entitiesRepository.state()
            )
            assertEquals(listOf(otherGameCache, otherEntityCache), dataCacheRepository.state())
        }
    }

    @Test
    fun `delete entity path params are parsed`() {
        val result = parametersToDeleteEntityRequest(parametersOf("game" to listOf("wow_classic"), "id" to listOf("42")))

        assertEquals(Either.Right(Game.WOW_CLASSIC to 42L), result)
    }

    @Test
    fun `delete entity with an unknown game is an invalid query param`() {
        val problem = parametersToDeleteEntityRequest(
            parametersOf("game" to listOf("WOW"), "id" to listOf("1"))
        ).leftOrNull()?.toProblem()

        assertEquals(HttpStatusCode.BadRequest.value, problem?.status)
        assertEquals("INVALID_QUERY_PARAMETER", problem?.code)
        assertEquals("invalid query param[game]: WOW\nallowed values: [wow, lol, wow_classic, wow_forever]", problem?.detail)
    }

    @Test
    fun `delete entity with a non numeric id is not found`() {
        val problem = parametersToDeleteEntityRequest(
            parametersOf("game" to listOf("wow"), "id" to listOf("abc"))
        ).leftOrNull()?.toProblem()

        assertEquals(HttpStatusCode.NotFound.value, problem?.status)
        assertEquals("NOT_FOUND", problem?.code)
        assertEquals("abc", problem?.detail)
    }

    @Test
    fun `groupExists rejects a region outside the blizzard regions without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client",
                setOf(Activities.checkEntitiesExist),
                "Method",
                "attacker.com#",
                "twisting-nether",
                Game.WOW
            )

            assertEquals(Either.Left(InvalidRegion), result)
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists returns not authorized for an anonymous client`() {
        runBlocking {
            val result =
                controller.groupExists(null, setOf(Activities.checkEntitiesExist), "Method", "eu", "twisting-nether", Game.WOW)
            assertEquals(Either.Left(NotAuthorized), result)
        }
    }

    @Test
    fun `groupExists returns not enough permissions when the client lacks the activity`() {
        runBlocking {
            val result = controller.groupExists("client", setOf(), "Method", "eu", "twisting-nether", Game.WOW)
            assertEquals(Either.Left(NotEnoughPermissions("client")), result)
        }
    }

    @Test
    fun `groupExists delegates to the service and returns its result`() {
        runBlocking {
            val lookup = GroupLookup.Tracked(WowGuild("method", "twisting-nether", "eu", 999), "view-1")
            `when`(groupsService.exists(WowEntityRequest("Method", "eu", "twisting-nether"), Game.WOW))
                .thenReturn(Either.Right(lookup))

            val result = controller.groupExists(
                "client",
                setOf(Activities.checkEntitiesExist),
                "Method",
                "eu",
                "twisting-nether",
                Game.WOW
            )

            assertEquals(Either.Right(lookup), result)
        }
    }

    @Test
    fun `groupExists checks a wow forever guild without realm`() {
        runBlocking {
            val lookup = GroupLookup.Untracked(WowForeverGuild("tsalab", "eu", 104078))
            `when`(groupsService.exists(WowForeverEntityRequest(name = "tsalab", region = "eu"), Game.WOW_FOREVER))
                .thenReturn(Either.Right(lookup))

            val result = controller.groupExists(
                "client",
                setOf(Activities.checkEntitiesExist),
                "tsalab",
                "eu",
                null,
                Game.WOW_FOREVER
            )

            assertEquals(Either.Right(lookup), result)
        }
    }

    @Test
    fun `groupExists rejects a wow guild without realm without calling the service`() {
        runBlocking {
            val result = controller.groupExists("client", setOf(Activities.checkEntitiesExist), "Method", "eu", null, Game.WOW)

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow forever guild with a realm without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "tsalab", "eu", "twisting-nether", Game.WOW_FOREVER
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects lol, which has no guilds, without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "Method", "eu", "twisting-nether", Game.LOL
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists checks a wow classic guild in the requested mode`() {
        runBlocking {
            val lookup = GroupLookup.Untracked(WowGuild("sanxei guild", "nightslayer", "eu", 999, WowClassicMode.ANNIVERSARY))
            `when`(
                groupsService.exists(
                    WowEntityRequest("sanxei guild", "eu", "nightslayer", mode = WowClassicMode.ANNIVERSARY),
                    Game.WOW_CLASSIC
                )
            ).thenReturn(Either.Right(lookup))

            val result = controller.groupExists(
                "client",
                setOf(Activities.checkEntitiesExist),
                "sanxei guild",
                "eu",
                "nightslayer",
                Game.WOW_CLASSIC,
                WowClassicMode.ANNIVERSARY
            )

            assertEquals(Either.Right(lookup), result)
        }
    }

    @Test
    fun `groupExists rejects a wow classic guild without mode without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "sanxei guild", "eu", "nightslayer", Game.WOW_CLASSIC
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow classic guild in the retail mode without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client",
                setOf(Activities.checkEntitiesExist),
                "sanxei guild",
                "eu",
                "nightslayer",
                Game.WOW_CLASSIC,
                WowClassicMode.DEFAULT
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow classic guild without realm without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "sanxei guild", "eu", null, Game.WOW_CLASSIC, WowClassicMode.ERA
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow guild with a mode without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "Method", "eu", "twisting-nether", Game.WOW, WowClassicMode.ERA
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow forever guild with a mode without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "tsalab", "eu", null, Game.WOW_FOREVER, WowClassicMode.ERA
            )

            assertTrue(result.isLeft { it is BadRequest })
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `groupExists rejects a wow forever guild outside the blizzard regions without calling the service`() {
        runBlocking {
            val result = controller.groupExists(
                "client", setOf(Activities.checkEntitiesExist), "tsalab", "attacker.com#", null, Game.WOW_FOREVER
            )

            assertEquals(Either.Left(InvalidRegion), result)
            verifyNoInteractions(groupsService)
        }
    }

    @Test
    fun `the latest data of an entity needs a client that can search entities`() {
        runBlocking {
            assertEquals(
                Either.Left(NotAuthorized),
                controller.getLatestData(null, setOf(Activities.searchEntity), basicWowRequest, Game.WOW)
            )
            assertEquals(
                Either.Left(NotEnoughPermissions("client")),
                controller.getLatestData("client", setOf(), basicWowRequest, Game.WOW)
            )
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `the latest data of an entity without any is not found`() {
        runBlocking {
            `when`(entitiesService.getLatestData(basicWowRequest, Game.WOW)).thenReturn(null)

            assertEquals(
                Either.Left(NotFound(basicWowRequest.name)),
                controller.getLatestData("client", setOf(Activities.searchEntity), basicWowRequest, Game.WOW)
            )
        }
    }

    @Test
    fun `the latest data of an entity is answered with its date even when it is old`() {
        runBlocking {
            val syncedAt = OffsetDateTime.now().minusDays(1)
            `when`(entitiesService.getLatestData(basicWowRequest, Game.WOW)).thenReturn(CachedData(basicWowData, true, syncedAt))

            assertEquals(
                Either.Right(SyncedEntityResponse(basicWowData, syncedAt)),
                controller.getLatestData("client", setOf(Activities.searchEntity), basicWowRequest, Game.WOW)
            )
        }
    }

    @Test
    fun `searching by name needs a client that can search entities`() {
        runBlocking {
            assertEquals(
                Either.Left(NotAuthorized),
                controller.search(null, setOf(Activities.searchEntity), "ka", Game.WOW)
            )
            assertEquals(
                Either.Left(NotEnoughPermissions("client")),
                controller.search("client", setOf(), "ka", Game.WOW)
            )
            verifyNoInteractions(entitiesService)
        }
    }

    @Test
    fun `searching by name needs two letters and a game that supports it`() {
        runBlocking {
            assertTrue(
                controller.search("client", setOf(Activities.searchEntity), "k", Game.WOW).leftOrNull() is BadRequest
            )
            verifyNoInteractions(entitiesService)

            `when`(entitiesService.search("ka", Game.LOL)).thenReturn(null)
            assertTrue(
                controller.search("client", setOf(Activities.searchEntity), "ka", Game.LOL).leftOrNull() is BadRequest
            )
        }
    }

    @Test
    fun `searching by name answers the matches`() {
        runBlocking {
            val matches = SearchEntitiesResponse(
                listOf(SearchedWowEntity("kakarona", "eu", "zuljin", WowSummary("Shaman", 3000.0)))
            )
            `when`(entitiesService.search("ka", Game.WOW)).thenReturn(matches)

            assertEquals(
                Either.Right(matches),
                controller.search("client", setOf(Activities.searchEntity), "ka", Game.WOW)
            )
        }
    }

    @Test
    fun `searching wow forever characters by name answers the matches`() {
        runBlocking {
            val matches = SearchEntitiesResponse(listOf(SearchedWowForeverEntity("sanxei", "tarde", "eu", null)))
            `when`(entitiesService.search("sanxei ta", Game.WOW_FOREVER)).thenReturn(matches)

            assertEquals(
                Either.Right(matches),
                controller.search("client", setOf(Activities.searchEntity), "sanxei ta", Game.WOW_FOREVER)
            )
        }
    }

    @Test
    fun `syncing an entity needs a client that can search entities`() {
        runBlocking {
            assertEquals(
                Either.Left(NotAuthorized),
                controller.sync(null, setOf(Activities.searchEntity), basicWowRequest, Game.WOW)
            )
            assertEquals(
                Either.Left(NotEnoughPermissions("client")),
                controller.sync("client", setOf(), basicWowRequest, Game.WOW)
            )
            verifyNoInteractions(entitySyncService)
        }
    }

    @Test
    fun `syncing an entity rejects other games, other types and unknown regions`() {
        runBlocking {
            val client = setOf(Activities.searchEntity)

            assertTrue(controller.sync("client", client, basicWowRequest, Game.WOW_CLASSIC).leftOrNull() is BadRequest)
            assertEquals(
                Either.Left(EntitiesDoNotMatchGame),
                controller.sync("client", client, WowForeverEntityRequest("sanxei", "tarde", "eu"), Game.WOW)
            )
            assertEquals(
                Either.Left(InvalidRegion),
                controller.sync("client", client, basicWowRequest.copy(region = "attacker.com#"), Game.WOW)
            )
            assertEquals(
                Either.Left(MissingSurname),
                controller.sync("client", client, basicWowForeverRequest.copy(surname = " "), Game.WOW_FOREVER)
            )
            verifyNoInteractions(entitySyncService)
        }
    }

    @Test
    fun `wow forever characters can be synced too`() {
        runBlocking {
            `when`(entitySyncService.sync(basicWowForeverRequest, Game.WOW_FOREVER))
                .thenReturn(Either.Left(EntityAlreadySyncing))

            assertEquals(
                Either.Left(EntityAlreadySyncing),
                controller.sync(
                    "client", setOf(Activities.searchEntity), basicWowForeverRequest, Game.WOW_FOREVER
                )
            )
        }
    }

    @Test
    fun `syncing an entity answers its data with the date`() {
        runBlocking {
            val syncedAt = OffsetDateTime.now()
            `when`(entitySyncService.sync(basicWowRequest, Game.WOW))
                .thenReturn(Either.Right(CachedData(basicWowData, false, syncedAt)))

            assertEquals(
                Either.Right(SyncedEntityResponse(basicWowData, syncedAt)),
                controller.sync("client", setOf(Activities.searchEntity), basicWowRequest, Game.WOW)
            )
        }
    }
}
