package com.kos.entities

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.NetworkError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.common.error.ControllerError
import com.kos.common.error.EntityAlreadySyncing
import com.kos.common.error.EntityWithoutData
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.common.error.TooManyEntitySyncs
import com.kos.datacache.BlizzardMockHelper
import com.kos.datacache.CachedData
import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.TestHelper.outdatedDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequest2
import com.kos.entities.domain.Entity
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.entities.sync.EntitySynchronizer
import com.kos.entities.sync.EntitySynchronizerProvider
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.leases.LeasesInMemoryRepository
import com.kos.sources.wow.WowEntityResolver
import com.kos.views.Game
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.mock
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import com.kos.common.error.NotFound as EntityNotFound

class EntitySyncServiceTest {

    private val blizzardClient = mock(BlizzardClient::class.java)
    private val dataCacheRepository = DataCacheInMemoryRepository()
    private val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
    private val eventStore = EventStoreInMemory()

    private fun service(
        maxSimultaneousSyncs: Int = 5,
        maxWaitForSlot: Duration = 5.seconds,
        synchronize: suspend (Entity) -> List<PartialFailure>
    ) =
        EntitySyncService(
            EntitiesService(
                entitiesRepository,
                EntityResolverProvider(WowEntityResolver(entitiesRepository, blizzardClient), mock(), mock(), mock()),
                mock(),
                DataCacheService(dataCacheRepository),
                eventStore
            ),
            EntitySynchronizerProvider(
                object : EntitySynchronizer {
                    override val game = Game.WOW
                    override val json = Json
                    override suspend fun synchronize(entities: List<Entity>) = entities.flatMap { synchronize(it) }
                },
                mock(), mock(), mock()
            ),
            LeasesInMemoryRepository(),
            maxSimultaneousSyncs,
            maxWaitForSlot
        )

    private suspend fun saveData(entity: Entity): List<PartialFailure> {
        dataCacheRepository.insert(listOf(DataCache(entity.id, wowDataCache.data, OffsetDateTime.now(), Game.WOW)))
        return listOf()
    }

    private suspend fun givenBlizzardKnows(request: WowEntityRequest, blizzardId: Long) {
        `when`(blizzardClient.getRetailProfile(request.region, request.realm, request.name))
            .thenReturn(BlizzardMockHelper.getCharacterProfile(request).map { it.copy(id = blizzardId) })
    }

    private suspend fun givenBlizzardAnswers(error: ClientError) {
        `when`(blizzardClient.getRetailProfile("eu", "zuljin", basicWowRequest.name)).thenReturn(Either.Left(error))
    }

    private suspend fun givenSaved(entity: WowEntity, vararg data: DataCache) {
        entitiesRepository.withState(EntitiesState(listOf(entity), listOf(), listOf()))
        dataCacheRepository.withState(data.toList())
    }

    private suspend fun savedEntities() = entitiesRepository.state().wowEntities

    private fun assertFails(expected: ControllerError, result: Either<ControllerError, CachedData>) =
        assertEquals(Either.Left(expected), result)

    @Test
    fun `a character we do not have is saved, synced and answered without going through the queue`() {
        runBlocking {
            givenBlizzardKnows(basicWowRequest, 12345)

            val result = service { saveData(it) }.sync(basicWowRequest, Game.WOW)

            assertEquals(false, result.getOrNull()?.isTooOld)
            assertEquals(listOf(basicWowEntity), savedEntities())
            assertEquals(listOf(), eventStore.state())
        }
    }

    @Test
    fun `a character synced less than 15 minutes ago is answered without syncing it again`() {
        runBlocking {
            givenSaved(basicWowEntity, wowDataCache)

            val result = service { error("it should not sync") }.sync(basicWowRequest, Game.WOW)

            assertEquals(wowDataCache.inserted, result.getOrNull()?.lastSyncedAt)
        }
    }

    @Test
    fun `a character with old data is synced again`() {
        runBlocking {
            givenSaved(basicWowEntity, outdatedDataCache)

            val result = service { saveData(it) }.sync(basicWowRequest, Game.WOW)

            assertEquals(false, result.getOrNull()?.isTooOld)
        }
    }

    @Test
    fun `a renamed character renames the one we have instead of saving it twice`() {
        runBlocking {
            givenSaved(basicWowEntity)
            val renamed = basicWowRequest.copy(name = "newname")
            givenBlizzardKnows(renamed, basicWowEntity.blizzardId)

            val result = service { saveData(it) }.sync(renamed, Game.WOW)

            assertTrue(result.isRight())
            assertEquals(listOf(basicWowEntity.copy(name = "newname")), savedEntities())
        }
    }

    @Test
    fun `a character blizzard does not know is not found and is not saved`() {
        runBlocking {
            givenBlizzardAnswers(NotFound)

            assertFails(
                EntityNotFound(basicWowRequest.name),
                service { saveData(it) }.sync(basicWowRequest, Game.WOW)
            )
            assertEquals(listOf(), savedEntities())
        }
    }

    @Test
    fun `a character is not reported as missing when blizzard does not answer`() {
        runBlocking {
            givenBlizzardAnswers(NetworkError("down"))

            assertFails(ThirdPartyUnavailable, service { saveData(it) }.sync(basicWowRequest, Game.WOW))
        }
    }

    @Test
    fun `a sync that fails tells a character without data from a third party that is down`() {
        runBlocking {
            givenSaved(basicWowEntity)
            fun failingWith(error: ClientError) = service { listOf(ThirdPartyCallFailed(it.id, error)) }

            assertFails(
                EntityWithoutData(basicWowRequest.name),
                failingWith(NotFound).sync(basicWowRequest, Game.WOW)
            )
            assertFails(ThirdPartyUnavailable, failingWith(NetworkError("down")).sync(basicWowRequest, Game.WOW))
        }
    }

    @Test
    fun `a character that is being synced is not synced at the same time, but another one is`() {
        runBlocking {
            givenSaved(basicWowEntity)
            givenBlizzardKnows(basicWowRequest2, 67890)
            val finish = CompletableDeferred<Unit>()
            val service = service { if (it.id == basicWowEntity.id) finish.await(); saveData(it) }

            val first = async(start = CoroutineStart.UNDISPATCHED) { service.sync(basicWowRequest, Game.WOW) }

            assertFails(EntityAlreadySyncing, service.sync(basicWowRequest, Game.WOW))
            assertTrue(service.sync(basicWowRequest2, Game.WOW).isRight())
            finish.complete(Unit)
            assertTrue(first.await().isRight())
        }
    }

    @Test
    fun `a sync over the maximum at once waits for another one to end`() {
        runBlocking {
            givenSaved(basicWowEntity)
            givenBlizzardKnows(basicWowRequest2, 67890)
            val finish = CompletableDeferred<Unit>()
            val service = service(maxSimultaneousSyncs = 1) {
                if (it.id == basicWowEntity.id) finish.await()
                saveData(it)
            }

            val first = async(start = CoroutineStart.UNDISPATCHED) { service.sync(basicWowRequest, Game.WOW) }
            val second = async(start = CoroutineStart.UNDISPATCHED) { service.sync(basicWowRequest2, Game.WOW) }

            assertEquals(listOf(basicWowEntity), savedEntities())
            finish.complete(Unit)
            assertTrue(first.await().isRight())
            assertTrue(second.await().isRight())
        }
    }

    @Test
    fun `a sync that waits too long for another one to end is rejected, and fits later`() {
        runBlocking {
            givenSaved(basicWowEntity)
            givenBlizzardKnows(basicWowRequest2, 67890)
            val finish = CompletableDeferred<Unit>()
            val service = service(maxSimultaneousSyncs = 1, maxWaitForSlot = 50.milliseconds) {
                finish.await()
                saveData(it)
            }

            val first = async(start = CoroutineStart.UNDISPATCHED) { service.sync(basicWowRequest, Game.WOW) }

            assertFails(TooManyEntitySyncs, service.sync(basicWowRequest2, Game.WOW))
            finish.complete(Unit)
            first.await()
            assertTrue(service.sync(basicWowRequest2, Game.WOW).isRight())
        }
    }

    @Test
    fun `an unexpected error leaves the character ready to be synced again`() {
        runBlocking {
            givenSaved(basicWowEntity)
            val failOnce = ArrayDeque(listOf(true))
            val service = service(maxSimultaneousSyncs = 1) {
                check(failOnce.removeFirstOrNull() == null) { "unexpected" }
                saveData(it)
            }

            assertThrows<IllegalStateException> { service.sync(basicWowRequest, Game.WOW) }

            assertTrue(service.sync(basicWowRequest, Game.WOW).isRight())
        }
    }
}
