package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.datacache.BlizzardMockHelper
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicRequest
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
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
                    val resolved = res.entities.single().first as WowEntityRequest
                    assertEquals(request.name, resolved.name)
                    assertEquals(WowClassicMode.ERA_HARDCORE, resolved.mode)
                    assertEquals(profile.getOrNull()!!.id, resolved.blizzardId)
                }
        }
    }

    @Test
    fun `looks the character up in the profile of the requested mode`() {
        runBlocking {
            val progressionRequest = request.copy(mode = WowClassicMode.PROGRESSION)
            stubProfile(WowClassicMode.PROGRESSION, BlizzardMockHelper.getCharacterProfile(request))

            val resolver = WowClassicEntityResolver(emptyRepository(), blizzardClient)

            resolver.resolve(listOf(progressionRequest))
                .let { res -> assertEquals(WowClassicMode.PROGRESSION, (res.entities.single().first as WowEntityRequest).mode) }
            verify(blizzardClient).getClassicProfile(WowClassicMode.PROGRESSION, request.region, request.realm, request.name)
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
    fun `a character already in the repository in the same mode is returned as existing without calling blizzard`() {
        runBlocking {
            val repo = EntitiesInMemoryRepository()
                .withState(EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf()))
            val resolver = WowClassicEntityResolver(repo, blizzardClient)

            resolver.resolve(listOf(request))
                .let { res -> assertEquals(listOf(basicWowClassicEntity to null), res.existing) }

            verifyNoInteractions(blizzardClient)
        }
    }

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
                    assertEquals(WowClassicMode.ERA, (res.entities.single().first as WowEntityRequest).mode)
                }
        }
    }
}
