package com.kos.eventsourcing.subscriptions.sync

import com.kos.assertTrue
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.riot.RiotClient
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper
import com.kos.entities.EntityResolverProvider
import com.kos.entities.groups.GroupSource
import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.subscriptions.EventProcessOutcome.Processed
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicGuildResolver
import com.kos.views.Game
import com.kos.views.ViewEntity
import com.kos.views.ViewsEventService
import com.kos.views.ViewsTestHelper
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsRepository
import com.kos.views.repository.ViewsState
import io.mockk.coVerify
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewsSyncProcessorTest {
    private val riotClient = Mockito.mock(RiotClient::class.java)
    private val blizzardClient = Mockito.mock(BlizzardClient::class.java)

    private val aggregateRoot = "/credentials/owner"
    private val operationId = "operation-distinct-from-view-id"

    @Test
    fun `viewsProcessor calls createView on VIEW_TO_BE_CREATED event, creates a view and emits its completion event`() {
        runBlocking {
            val (viewsEventService, viewsRepository) = createService(
                ViewsState(listOf(), listOf()),
                EntitiesTestHelper.emptyEntitiesState
            )

            val spiedService = spyk(viewsEventService)

            val eventData =
                ViewToBeCreatedEvent(ViewsTestHelper.id, "name", true, listOf(), Game.LOL, "owner", false, null)
            val eventWithVersion = EventWithVersion(
                1L,
                Event(aggregateRoot, operationId, eventData, "owner")
            )

            val outcome = ViewsEventProcessor(eventWithVersion, spiedService).process()
            coVerify { spiedService.createView(eq(eventData)) }

            assertEquals(
                Processed(
                    ViewCreatedEvent(
                        ViewsTestHelper.id,
                        ViewsTestHelper.name,
                        ViewsTestHelper.owner, listOf(), true, Game.LOL, false, null
                    )
                ),
                outcome
            )

            assertView(viewsRepository, ViewsTestHelper.name)
        }
    }

    @Test
    fun `viewsProcessor calls edit view on VIEW_TO_BE_EDITED event, edits a view and emits its completion event`() {
        runBlocking {
            val (viewsEventService, viewsRepository) = createService(
                ViewsState(
                    listOf(ViewsTestHelper.basicSimpleLolView),
                    ViewsTestHelper.basicSimpleLolView.entitiesIds.map {
                        ViewEntity(
                            it,
                            ViewsTestHelper.basicSimpleLolView.id,
                            "alias"
                        )
                    }),
                EntitiesTestHelper.emptyEntitiesState
            )

            val spiedService = spyk(viewsEventService)

            val newName = "new-name"
            val eventData = ViewToBeEditedEvent(ViewsTestHelper.id, newName, true, listOf(), Game.LOL, false)
            val eventWithVersion = EventWithVersion(
                1L,
                Event(aggregateRoot, operationId, eventData, "owner")
            )

            val outcome = ViewsEventProcessor(eventWithVersion, spiedService).process()
            coVerify { spiedService.editView(eq(eventData)) }

            assertEquals(
                Processed(
                    ViewEditedEvent(ViewsTestHelper.id, newName, listOf(), true, Game.LOL, false)
                ),
                outcome
            )

            assertView(viewsRepository, newName)
        }
    }

    @Test
    fun `viewsProcessor calls patch view on VIEW_TO_BE_PATCHED event, patches a view and emits its completion event`() {
        runBlocking {
            val (viewsEventService, viewsRepository) = createService(
                ViewsState(
                    listOf(ViewsTestHelper.basicSimpleLolView),
                    ViewsTestHelper.basicSimpleLolView.entitiesIds.map {
                        ViewEntity(
                            it,
                            ViewsTestHelper.basicSimpleLolView.id,
                            "alias"
                        )
                    }),
                EntitiesTestHelper.emptyEntitiesState
            )

            val spiedService = spyk(viewsEventService)
            val newName = "newName"
            val eventData = ViewToBePatchedEvent(ViewsTestHelper.id, newName, null, null, Game.LOL, false)
            val eventWithVersion = EventWithVersion(
                1L,
                Event(aggregateRoot, operationId, eventData, "owner")
            )

            val outcome = ViewsEventProcessor(eventWithVersion, spiedService).process()
            coVerify { spiedService.patchView(eq(eventData)) }

            assertEquals(
                Processed(
                    ViewPatchedEvent(ViewsTestHelper.id, newName, null, null, Game.LOL, false)
                ),
                outcome
            )

            assertView(viewsRepository, newName)
        }
    }

    @Test
    fun `viewsProcessor joins the view on VIEW_OWNER_TO_BE_JOINED and emits that the owner joined`() {
        runBlocking {
            val (viewsEventService, viewsRepository) = createService(
                ViewsState(listOf(ViewsTestHelper.basicSimpleWowView), listOf()),
                EntitiesTestHelper.emptyEntitiesState
            )
            val eventData = ViewOwnerToBeJoinedEvent(ViewsTestHelper.id, "sanxei")
            val eventWithVersion = EventWithVersion(1L, Event(aggregateRoot, operationId, eventData, "sanxei"))

            val outcome = ViewsEventProcessor(eventWithVersion, viewsEventService).process()

            assertEquals(Processed(ViewOwnerJoinedEvent(ViewsTestHelper.id, "sanxei")), outcome)
            assertEquals(listOf(ViewsTestHelper.owner, "sanxei"), viewsRepository.get(ViewsTestHelper.id)?.owners)
        }
    }

    @Test
    fun `viewsProcessor leaves the view on VIEW_OWNER_TO_BE_LEFT and emits that the owner left`() {
        runBlocking {
            val (viewsEventService, viewsRepository) = createService(
                ViewsState(
                    listOf(ViewsTestHelper.basicSimpleWowView.copy(owners = listOf("owner", "sanxei"))),
                    listOf()
                ),
                EntitiesTestHelper.emptyEntitiesState
            )
            val eventData = ViewOwnerToBeLeftEvent(ViewsTestHelper.id, "sanxei")
            val eventWithVersion = EventWithVersion(1L, Event(aggregateRoot, operationId, eventData, "sanxei"))

            val outcome = ViewsEventProcessor(eventWithVersion, viewsEventService).process()

            assertEquals(Processed(ViewOwnerLeftEvent(ViewsTestHelper.id, "sanxei")), outcome)
            assertEquals(listOf(ViewsTestHelper.owner), viewsRepository.get(ViewsTestHelper.id)?.owners)
        }
    }

    private suspend fun createService(
        viewsState: ViewsState,
        entitiesState: EntitiesState,
    ): Pair<ViewsEventService, ViewsRepository> {
        val viewsRepository = ViewsInMemoryRepository()
            .withState(viewsState)
        val entitiesRepository = EntitiesInMemoryRepository()
            .withState(entitiesState)
        val wowGuildsRepository = WowGuildsInMemoryRepository()

        val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
        val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, WowSeasonInMemoryRepository())
        val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
        val wowClassicGuildResolver = WowClassicGuildResolver(entitiesRepository, blizzardClient, wowClassicResolver)
        val lolResolver = LolEntityResolver(entitiesRepository, riotClient)

        val groupsService = GroupsService(
            wowGuildsRepository,
            mapOf(
                Game.WOW to GroupSource(wowGuildResolver, mock()),
                Game.WOW_CLASSIC to GroupSource(wowClassicGuildResolver, mock())
            )
        )

        val entitiesResolver = EntityResolverProvider(
            wowResolver = wowResolver,
            wowClassicResolver = wowClassicResolver,
            lolResolver = lolResolver,
            wowForeverResolver = mock()
        )

        val entitiesService = EntitiesService(entitiesRepository, entitiesResolver, mock(), mock(), mock())
        val credentialsService = createCredentialsService(
            CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(
                    listOf(Credentials(ViewsTestHelper.owner, "hash"), Credentials("sanxei", "hash"))
                )
            )
        )
        return Pair(
            ViewsEventService(viewsRepository, entitiesService, groupsService, credentialsService),
            viewsRepository
        )
    }

    private suspend fun assertView(viewsRepository: ViewsRepository, name: String) {
        assertEquals(1, viewsRepository.state().views.size)
        val insertedView = viewsRepository.state().views.first()
        assertEquals(ViewsTestHelper.id, insertedView.id)
        assertEquals(name, insertedView.name)
        assertEquals(listOf(ViewsTestHelper.owner), insertedView.owners)
        assertEquals(listOf(), insertedView.entitiesIds)
        assertTrue(insertedView.published)
    }
}