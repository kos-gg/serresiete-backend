package com.kos.sources

import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.raiderio.RaiderIoClient
import com.kos.clients.riot.RiotClient
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper
import com.kos.entities.EntityResolverProvider
import com.kos.entities.domain.LolEntity
import com.kos.entities.domain.WowEntity
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.subscriptions.sync.GameSyncEventProcessor
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.lol.LolEntitySynchronizer
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wow.WowEntitySynchronizer
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicEntitySynchronizer
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.views.Game
import com.kos.views.ViewsTestHelper
import com.kos.views.repository.ViewsInMemoryRepository
import io.mockk.coVerify
import org.mockito.Mockito.mock
import kotlin.test.assertEquals

abstract class SyncGameCharactersTestCommon {
    protected val raiderIoClient: RaiderIoClient = mock(RaiderIoClient::class.java)
    protected val riotClient: RiotClient = mock(RiotClient::class.java)
    protected val blizzardClient: BlizzardClient = mock(BlizzardClient::class.java)
    protected val blizzardDatabaseClient: WowItemsDatabaseRepository = mock(WowItemsDatabaseRepository::class.java)

    protected suspend fun createService(): Pair<EntitiesService, DataCacheRepository> {
        val entitiesRepository = EntitiesInMemoryRepository().withState(
            EntitiesState(
                listOf(EntitiesTestHelper.basicWowEntity),
                listOf(EntitiesTestHelper.basicWowClassicEntity),
                listOf(EntitiesTestHelper.basicLolEntity)
            )
        )

        val viewsRepository = ViewsInMemoryRepository()

        val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
        val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
        val lolResolver = LolEntityResolver(entitiesRepository, riotClient)

        val entitiesResolver = EntityResolverProvider(
            wowResolver = wowResolver,
            wowClassicResolver = wowClassicResolver,
            lolResolver = lolResolver,
            wowForeverResolver = mock()
        )

        val dataCacheRepository = DataCacheInMemoryRepository()
        val entitiesService =
            EntitiesService(entitiesRepository, entitiesResolver, mock(), mock(), mock())

        return Pair(entitiesService, dataCacheRepository)
    }

    protected fun createEventWithVersion(eventType: EventData, game: Game): EventWithVersion {
        val payload = when (eventType) {
            is ViewCreatedEvent -> eventType.copy(game = game)
            is ViewEditedEvent -> eventType.copy(game = game)
            is ViewPatchedEvent -> eventType.copy(game = game)
            else -> eventType
        }
        return EventWithVersion(1L, Event("/credentials/owner", ViewsTestHelper.id, payload, "owner"))
    }

    protected suspend fun assertLolCacheInvocation(
        entityToVerify: LolEntity,
        eventWithVersion: EventWithVersion,
        entitiesService: EntitiesService,
        dataCacheRepository: DataCacheRepository,
        lolEntitySynchronizer: LolEntitySynchronizer,
        shouldCache: Boolean,
        expectedCacheSize: Int
    ) {
        GameSyncEventProcessor(
            eventWithVersion,
            entitiesService,
            lolEntitySynchronizer
        ).process()

        if (shouldCache) {
            coVerify {
                lolEntitySynchronizer.synchronize(eq(listOf(entityToVerify)))
            }
        } else {
            coVerify(exactly = 0) { lolEntitySynchronizer.synchronize(any()) }
        }

        assertEquals(expectedCacheSize, dataCacheRepository.state().size)
    }

    protected suspend fun assertWowCacheInvocation(
        entityToVerify: WowEntity,
        eventWithVersion: EventWithVersion,
        entitiesService: EntitiesService,
        dataCacheRepository: DataCacheRepository,
        wowEntityCacheService: WowEntitySynchronizer,
        shouldCache: Boolean,
        expectedCacheSize: Int
    ) {
        GameSyncEventProcessor(
            eventWithVersion,
            entitiesService,
            wowEntityCacheService
        ).process()

        if (shouldCache) {
            coVerify {
                wowEntityCacheService.synchronize(eq(listOf(entityToVerify)))
            }
        } else {
            coVerify(exactly = 0) { wowEntityCacheService.synchronize(any()) }
        }

        assertEquals(expectedCacheSize, dataCacheRepository.state().size)
    }

    protected suspend fun assertWowClassicCacheInvocation(
        entityToVerify: WowEntity,
        eventWithVersion: EventWithVersion,
        entitiesService: EntitiesService,
        dataCacheRepository: DataCacheRepository,
        wowClassicEntityCacheService: WowClassicEntitySynchronizer,
        shouldCache: Boolean,
        expectedCacheSize: Int
    ) {
        GameSyncEventProcessor(
            eventWithVersion,
            entitiesService,
            wowClassicEntityCacheService
        ).process()

        if (shouldCache) {
            coVerify {
                wowClassicEntityCacheService.synchronize(eq(listOf(entityToVerify)))
            }
        } else {
            coVerify(exactly = 0) { wowClassicEntityCacheService.synchronize(any()) }
        }

        assertEquals(expectedCacheSize, dataCacheRepository.state().size)
    }
}