package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.datacache.BlizzardMockHelper
import com.kos.entities.EntitiesTestHelper
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.eventsourcing.events.ViewCreatedEvent
import com.kos.eventsourcing.events.ViewEditedEvent
import com.kos.eventsourcing.events.ViewPatchedEvent
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.sources.SyncGameCharactersTestCommon
import com.kos.views.Game
import com.kos.views.ViewsTestHelper
import com.kos.views.ViewsTestHelper.owner
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.`when`
import kotlin.test.Test

class WowClassicSyncProcessorTest : SyncGameCharactersTestCommon() {

    @Test
    fun `syncWowClassicCharactersProcessor calls cache on VIEW_CREATED with WOW_CLASSIC game`() = runBlocking {
        stubWowClassicEntitySync()

        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewCreatedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                ViewsTestHelper.owner,
                listOf(EntitiesTestHelper.basicWowClassicEntity.id),
                true,
                Game.WOW_CLASSIC,
                ViewsTestHelper.featured,
                null
            ), Game.WOW_CLASSIC
        )

        val wowClassicEntityCacheService = WowClassicEntitySynchronizer(
            dataCacheRepository,
            entitiesRepository = EntitiesInMemoryRepository(),
            raiderIoClient,
            blizzardClient,
            blizzardDatabaseClient,

            )
        val spied = spyk(wowClassicEntityCacheService)
        assertWowClassicCacheInvocation(

            EntitiesTestHelper.basicWowClassicEntity,
            eventWithVersion,
            charactersService,
            dataCacheRepository,
            spied,
            true,
            1
        )
    }

    @Test
    fun `syncWowClassicCharactersProcessor calls cache on VIEW_EDITED with WOW game`() = runBlocking {
        stubWowClassicEntitySync()

        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewEditedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                listOf(EntitiesTestHelper.basicWowClassicEntity.id),
                true,
                Game.WOW_CLASSIC,
                ViewsTestHelper.featured
            ), Game.WOW_CLASSIC
        )

        val wowClassicEntityCacheService = WowClassicEntitySynchronizer(
            dataCacheRepository,
            entitiesRepository = EntitiesInMemoryRepository(),
            raiderIoClient,
            blizzardClient,
            blizzardDatabaseClient,

            )
        val spied = spyk(wowClassicEntityCacheService)
        assertWowClassicCacheInvocation(

            EntitiesTestHelper.basicWowClassicEntity,
            eventWithVersion,
            charactersService,
            dataCacheRepository,
            spied,
            true,
            1
        )

    }

    @Test
    fun `syncWowClassicCharactersProcessor calls cache on VIEW_PATCHED with WOW game`() = runBlocking {
        stubWowClassicEntitySync()

        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewPatchedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                listOf(EntitiesTestHelper.basicWowClassicEntity.id),
                true,
                Game.WOW_CLASSIC,
                ViewsTestHelper.featured
            ), Game.WOW_CLASSIC
        )


        val wowClassicEntityCacheService = WowClassicEntitySynchronizer(
            dataCacheRepository,
            entitiesRepository = EntitiesInMemoryRepository(),
            raiderIoClient,
            blizzardClient,
            blizzardDatabaseClient,

            )
        val spied = spyk(wowClassicEntityCacheService)
        assertWowClassicCacheInvocation(

            EntitiesTestHelper.basicWowClassicEntity,
            eventWithVersion,
            charactersService,
            dataCacheRepository,
            spied,
            true,
            1
        )
    }

    @Test
    fun `should ignore not related events`() {
        runBlocking {
            val (charactersService, dataCacheRepository) = createService()

            val eventWithVersion = createEventWithVersion(
                ViewToBeCreatedEvent(
                    ViewsTestHelper.id,
                    ViewsTestHelper.name,
                    false,
                    listOf(EntitiesTestHelper.basicWowClassicRequest),
                    Game.WOW_CLASSIC,
                    owner,
                    ViewsTestHelper.featured,
                    null
                ), Game.WOW_CLASSIC
            )


            val wowClassicEntityCacheService = WowClassicEntitySynchronizer(
                dataCacheRepository,
                entitiesRepository = EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                blizzardDatabaseClient,

                )
            val spied = spyk(wowClassicEntityCacheService)
            assertWowClassicCacheInvocation(

                EntitiesTestHelper.basicWowClassicEntity,
                eventWithVersion,
                charactersService,
                dataCacheRepository,
                spied,
                false,
                0
            )
        }
    }

    private suspend fun stubWowClassicEntitySync() {
        val entity = EntitiesTestHelper.basicWowClassicEntity
        `when`(blizzardClient.getClassicProfile(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(BlizzardMockHelper.getCharacterProfile(entity))
        `when`(blizzardClient.getCharacterMedia(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(BlizzardMockHelper.getCharacterMedia(entity))
        `when`(blizzardClient.getCharacterEquipment(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(BlizzardMockHelper.getCharacterEquipment())
        `when`(blizzardClient.getCharacterStats(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(BlizzardMockHelper.getCharacterStats())
        `when`(blizzardClient.getCharacterSpecializations(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(BlizzardMockHelper.getCharacterSpecializations())
        `when`(blizzardClient.getItemMedia(entity.mode!!, entity.region, 18421))
            .thenReturn(BlizzardMockHelper.getItemMedia())
        `when`(blizzardClient.getItem(entity.mode!!, entity.region, 18421))
            .thenReturn(BlizzardMockHelper.getWowItemResponse())
        `when`(raiderIoClient.wowheadEmbeddedCalculator(entity.region, entity.realm, entity.name))
            .thenReturn(Either.Right("030030303-02020202-"))
    }
}