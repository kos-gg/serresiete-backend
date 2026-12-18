package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.datacache.BlizzardMockHelper
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicRequest
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.Resolved
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.Game
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.*
import kotlin.test.Test
import kotlin.test.assertEquals

class WowClassicEntityResolverTest {
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val request = basicWowClassicRequest

    private suspend fun stubProfile(mode: WowClassicMode, result: Either<com.kos.clients.ClientError, com.kos.entities.domain.WowCharacter>) {
        `when`(blizzardClient.getClassicProfile(mode, request.region, request.realm, request.name)).thenReturn(result)
    }

    private suspend fun emptyRepository() =
        EntitiesInMemoryRepository().withState(EntitiesState(listOf(), listOf(), listOf()))

    @Test
    fun `resolves a new character in its mode and keeps the mode`() {
        runBlocking {
            val profile = BlizzardMockHelper.getCharacterProfile(request)
            stubProfile(WowClassicMode.ERA_HARDCORE, profile)

            val resolver = WowClassicEntityResolver(emptyRepository(), blizzardClient)

            resolver.resolve(listOf(request))
                .let { res ->
                    val resolved = res.entities.single().value as WowEntityRequest
                    assertEquals(request.name, resolved.name)
                    assertEquals(WowClassicMode.ERA_HARDCORE, resolved.mode)
                    assertEquals(profile.getOrNull()!!.id, resolved.blizzardId)
                }
        }
    }

    @Test
    fun `looks the character up in the profile of the requested mode`() {
        runBlocking {
            val anniversaryRequest = request.copy(mode = WowClassicMode.ANNIVERSARY)
            stubProfile(WowClassicMode.ANNIVERSARY, BlizzardMockHelper.getCharacterProfile(request))

            val resolver = WowClassicEntityResolver(emptyRepository(), blizzardClient)

            resolver.resolve(listOf(anniversaryRequest))
                .let { res -> assertEquals(WowClassicMode.ANNIVERSARY, (res.entities.single().value as WowEntityRequest).mode) }
            verify(blizzardClient).getClassicProfile(WowClassicMode.ANNIVERSARY, request.region, request.realm, request.name)
        }
    }

    @Test
    fun `a character that blizzard could not check is reported as unchecked`() {
        runBlocking {
            stubProfile(WowClassicMode.ERA_HARDCORE, Either.Left(TimeoutError("timeout")))

            val resolver = WowClassicEntityResolver(emptyRepository(), blizzardClient)

            resolver.resolve(listOf(request))
                .let { res ->
                    assertEquals(listOf(), res.entities)
                    assertEquals(listOf<EntityRequest>(request), res.unchecked)
                }
        }
    }

    @Test
    fun `a character not found in blizzard is neither resolved nor unchecked`() {
        runBlocking {
            stubProfile(WowClassicMode.ERA_HARDCORE, Either.Left(NotFound))

            val resolver = WowClassicEntityResolver(emptyRepository(), blizzardClient)

            resolver.resolve(listOf(request))
                .let { res ->
                    assertEquals(listOf(), res.entities)
                    assertEquals(listOf(), res.unchecked)
                }
        }
    }

    @Test
    fun `a character already in the repository in a mode without deaths is returned as existing without calling blizzard`() {
        runBlocking {
            val eraEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ERA)
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(eraEntity), listOf()))
            val resolver = WowClassicEntityResolver(repo, blizzardClient)

            val eraRequest = request.copy(mode = WowClassicMode.ERA)
            resolver.resolve(listOf(eraRequest))
                .let { res -> assertEquals(listOf(Resolved(eraRequest, eraEntity)), res.existing) }

            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `a hardcore character is reused by its blizzard id keeping the request it was resolved from`() {
        runBlocking {
            stubProfileWithId(basicWowClassicEntity.blizzardId)
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf()))

            WowClassicEntityResolver(repo, blizzardClient).resolve(listOf(request))
                .let { res ->
                    assertEquals(listOf(), res.entities)
                    assertEquals(listOf(Resolved(request, basicWowClassicEntity)), res.existing)
                }
        }
    }

    @Test
    fun `a hardcore character whose name now belongs to another character resolves to a new entity`() {
        runBlocking {
            stubProfileWithId(999)
            val oldPepe = basicWowClassicEntity
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(oldPepe), listOf()))

            val resolved = WowClassicEntityResolver(repo, blizzardClient).resolve(listOf(request))
            val inserted = repo.insert(resolved.entities.map { it.value }, Game.WOW_CLASSIC)

            assertEquals(listOf(), resolved.existing)
            assertEquals(listOf(999L), inserted.map { (it as WowEntity).blizzardId })
            assertEquals(listOf(oldPepe.id, inserted.single().id), repo.get(Game.WOW_CLASSIC).map { it.id })
            assertEquals(oldPepe, repo.get(oldPepe.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a renamed hardcore character is reused by its blizzard id and gets its new name`() {
        runBlocking {
            stubProfileWithId(basicWowClassicEntity.blizzardId)
            val renamed = basicWowClassicEntity.copy(name = "oldname")
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(renamed), listOf()))

            WowClassicEntityResolver(repo, blizzardClient).resolve(listOf(request))
                .let { res -> assertEquals(listOf(Resolved(request, basicWowClassicEntity)), res.existing) }

            assertEquals(basicWowClassicEntity, repo.get(renamed.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a hardcore request carrying the blizzard id of a tracked character is resolved without calling blizzard`() {
        runBlocking {
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf()))

            val requestWithId = request.copy(blizzardId = basicWowClassicEntity.blizzardId)
            WowClassicEntityResolver(repo, blizzardClient)
                .resolve(listOf(requestWithId))
                .let { res -> assertEquals(listOf(Resolved(requestWithId, basicWowClassicEntity)), res.existing) }

            verifyNoInteractions(blizzardClient)
        }
    }

    private suspend fun stubProfileWithId(id: Long) =
        stubProfile(
            WowClassicMode.ERA_HARDCORE,
            Either.Right(BlizzardMockHelper.getCharacterProfile(request).getOrNull()!!.copy(id = id))
        )

    @Test
    fun `the same character tracked in another mode is a different entity`() {
        runBlocking {
            val eraRequest = request.copy(mode = WowClassicMode.ERA)
            stubProfile(WowClassicMode.ERA, BlizzardMockHelper.getCharacterProfile(request))
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf()))
            val resolver = WowClassicEntityResolver(repo, blizzardClient)

            resolver.resolve(listOf(eraRequest))
                .let { res ->
                    assertEquals(listOf(), res.existing)
                    assertEquals(WowClassicMode.ERA, (res.entities.single().value as WowEntityRequest).mode)
                }
        }
    }
}
