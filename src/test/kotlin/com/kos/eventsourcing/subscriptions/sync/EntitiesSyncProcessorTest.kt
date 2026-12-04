package com.kos.eventsourcing.subscriptions.sync

import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.guilds.repository.WowGuildsInMemoryRepository
import com.kos.entities.guilds.GuildUpdater
import org.mockito.Mockito.mock
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.riot.RiotClient
import com.kos.entities.EntitiesService
import com.kos.entities.EntityResolverProvider
import com.kos.entities.domain.WowEntity
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.ViewDeletedEvent
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.lol.LolEntityUpdater
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicGuildUpdater
import com.kos.views.Game
import com.kos.views.SimpleView
import com.kos.views.ViewEntity
import com.kos.views.ViewsTestHelper
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito
import kotlin.test.Test
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wowclassic.WowClassicGuildResolver
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository

class EntitiesSyncProcessorTest {
    private val riotClient = Mockito.mock(RiotClient::class.java)
    private val blizzardClient = Mockito.mock(BlizzardClient::class.java)

    private val aggregateRoot = "/credentials/owner"

    @Test
    fun `charactersProcessor deletes characters that are not present on any view when a view has been deleted`() {
        runBlocking {
            val charactersFromDeletedView: List<Long> = listOf(1, 2, 3)
            val expectedRemainingCharacters: List<Long> = listOf(1, 4, 5)
            val wowClassicRemainingView =
                SimpleView("1", "wowClassicView", "owner", true, expectedRemainingCharacters, Game.WOW_CLASSIC, true)
            val viewsRepository = ViewsInMemoryRepository().withState(
                ViewsState(
                    listOf(wowClassicRemainingView),
                    wowClassicRemainingView.entitiesIds.map {
                        ViewEntity(
                            it,
                            wowClassicRemainingView.id,
                            "alias"
                        )
                    })
            )
            val wowClassicCharacters =
                (1..5).map { WowEntity(it.toLong(), it.toString(), it.toString(), it.toString(), it.toLong()) }
            val entitiesRepository = EntitiesInMemoryRepository(viewsRepository = viewsRepository).withState(
                EntitiesState(
                    wowEntities = listOf(),
                    lolEntities = listOf(),
                    wowClassicEntities = wowClassicCharacters
                )
            )

            val wowGuildsRepository = WowGuildsInMemoryRepository()

            val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
            val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, WowSeasonInMemoryRepository())
            val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
            val wowClassicGuildResolver = WowClassicGuildResolver(entitiesRepository, blizzardClient, wowClassicResolver)
            val lolResolver = LolEntityResolver(entitiesRepository, riotClient)

            val lolUpdater = LolEntityUpdater(riotClient, entitiesRepository)
            val wowClassicGuildUpdater =
                WowClassicGuildUpdater(wowClassicGuildResolver, entitiesRepository, viewsRepository, DataCacheInMemoryRepository())
            val wowGuildUpdater = GuildUpdater(wowGuildResolver, entitiesRepository, viewsRepository)

            val entitiesResolver = EntityResolverProvider(
                wowResolver = wowResolver,
                wowGuildResolver = wowGuildResolver,
                wowClassicResolver = wowClassicResolver,
                wowClassicGuildResolver = wowClassicGuildResolver,
                lolResolver = lolResolver,
                wowForeverResolver = mock(),
                wowForeverGuildResolver = mock()
            )


            val service = EntitiesService(
                entitiesRepository,
                wowGuildsRepository,
                entitiesResolver,
                wowGuildResolver,
                lolUpdater,
                wowClassicGuildUpdater,
                wowGuildUpdater,
                mock(),
                mock(),
                mock(),
                mock()
            )

            val eventData =
                ViewDeletedEvent(
                    "deleted",
                    "name",
                    "owner",
                    charactersFromDeletedView,
                    true,
                    Game.WOW_CLASSIC,
                    false
                )

            val eventWithVersion = EventWithVersion(
                1L,
                Event(aggregateRoot, ViewsTestHelper.id, eventData, "owner")
            )

            EntitiesEventProcessor(eventWithVersion, service).process()
            kotlin.test.assertEquals(
                expectedRemainingCharacters,
                entitiesRepository.state().wowClassicEntities.map { it.id })

        }
    }

    @Test
    fun `a failure while cleaning up entities reaches the subscription instead of being swallowed`() {
        runBlocking {
            val service = mockk<EntitiesService>()
            coEvery { service.getViewsFromEntity(1, Game.WOW_CLASSIC) } throws IllegalStateException("database is down")
            val eventData = ViewDeletedEvent("deleted", "name", "owner", listOf(1), true, Game.WOW_CLASSIC, false)
            val eventWithVersion = EventWithVersion(1L, Event(aggregateRoot, ViewsTestHelper.id, eventData, "owner"))

            assertThrows<IllegalStateException> {
                EntitiesEventProcessor(eventWithVersion, service).process()
            }
        }
    }
}
