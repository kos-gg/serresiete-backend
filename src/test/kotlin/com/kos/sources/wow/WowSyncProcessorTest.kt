package com.kos.sources.wow

import com.kos.datacache.RaiderIoMockHelper
import com.kos.entities.EntitiesTestHelper
import com.kos.entities.domain.withAlias
import com.kos.eventsourcing.events.ViewCreatedEvent
import com.kos.eventsourcing.events.ViewEditedEvent
import com.kos.eventsourcing.events.ViewPatchedEvent
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.sources.SyncGameCharactersTestCommon
import com.kos.sources.wow.staticdata.wowseason.WowSeason
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonsState
import com.kos.views.Game
import com.kos.views.ViewsTestHelper
import com.kos.views.ViewsTestHelper.owner
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.`when`
import kotlin.test.Test

class WowSyncProcessorTest : SyncGameCharactersTestCommon() {

    private val season = WowSeason(1, "Default Season", "default-season", 1, "", true)

    private suspend fun wowSeasonRepository() =
        WowSeasonInMemoryRepository().withState(WowSeasonsState(listOf(season)))

    @Test
    fun `wowEntitySynchronizer calls cache on VIEW_CREATED with WOW game`() = runBlocking {
        `when`(raiderIoClient.cutoff(season.slug))
            .thenReturn(RaiderIoMockHelper.cutoff())
        `when`(raiderIoClient.get(EntitiesTestHelper.basicWowEntity))
            .thenReturn(RaiderIoMockHelper.get(EntitiesTestHelper.basicWowEntity))

        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewCreatedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                owner,
                listOf(EntitiesTestHelper.basicWowEntity.id),
                true,
                Game.WOW,
                ViewsTestHelper.featured,
                null
            ), Game.WOW
        )

        val service = WowEntitySynchronizer(dataCacheRepository, raiderIoClient, blizzardClient, wowSeasonRepository())
        val spied = spyk(service)

        assertWowCacheInvocation(
            EntitiesTestHelper.basicWowEntity,
            eventWithVersion,
            charactersService,
            dataCacheRepository,
            spied,
            true,
            1
        )
    }

    @Test
    fun `wowEntitySynchronizer calls cache on VIEW_EDITED with WOW game`() = runBlocking {
        `when`(raiderIoClient.cutoff(season.slug)).thenReturn(RaiderIoMockHelper.cutoff())
        `when`(raiderIoClient.get(EntitiesTestHelper.basicWowEntity))
            .thenReturn(RaiderIoMockHelper.get(EntitiesTestHelper.basicWowEntity))
        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewEditedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                listOf(EntitiesTestHelper.basicWowEntity.id),
                true,
                Game.WOW,
                ViewsTestHelper.featured
            ), Game.WOW
        )

        val service = WowEntitySynchronizer(dataCacheRepository, raiderIoClient, blizzardClient, wowSeasonRepository())
        val spied = spyk(service)

        assertWowCacheInvocation(
            EntitiesTestHelper.basicWowEntity,
            eventWithVersion,
            charactersService,
            dataCacheRepository,
            spied,
            true,
            1
        )
    }

    @Test
    fun `wowEntitySynchronizer calls cache on VIEW_PATCHED with WOW game`() = runBlocking {
        `when`(raiderIoClient.cutoff(season.slug)).thenReturn(RaiderIoMockHelper.cutoff())
        `when`(raiderIoClient.get(EntitiesTestHelper.basicWowEntity))
            .thenReturn(RaiderIoMockHelper.get(EntitiesTestHelper.basicWowEntity))
        val (charactersService, dataCacheRepository) = createService()

        val eventWithVersion = createEventWithVersion(
            ViewPatchedEvent(
                ViewsTestHelper.id,
                ViewsTestHelper.name,
                listOf(EntitiesTestHelper.basicWowEntity.id),
                true,
                Game.WOW,
                ViewsTestHelper.featured
            ), Game.WOW
        )

        val service = WowEntitySynchronizer(dataCacheRepository, raiderIoClient, blizzardClient, wowSeasonRepository())
        val spied = spyk(service)

        assertWowCacheInvocation(
            EntitiesTestHelper.basicWowEntity,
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
                    listOf(EntitiesTestHelper.basicWowRequest.withAlias(null)),
                    Game.WOW,
                    owner,
                    ViewsTestHelper.featured,
                    null
                ), Game.WOW
            )

            val service = WowEntitySynchronizer(dataCacheRepository, raiderIoClient, blizzardClient, wowSeasonRepository())
            val spied = spyk(service)

            assertWowCacheInvocation(
                EntitiesTestHelper.basicWowEntity,
                eventWithVersion,
                charactersService,
                dataCacheRepository,
                spied,
                false,
                0
            )
        }
    }
}
