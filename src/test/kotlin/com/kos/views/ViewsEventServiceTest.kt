package com.kos.views

import arrow.core.Either
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toGuildRoster
import com.kos.clients.domain.GetWowRosterResponse
import com.kos.clients.domain.WowCharacterResponse
import com.kos.clients.domain.WowGuildResponse
import com.kos.clients.domain.WowMemberResponse
import com.kos.clients.riot.RiotClient
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.datacache.BlizzardMockHelper
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicLolEntity2
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity2
import com.kos.entities.EntitiesTestHelper.emptyEntitiesState
import com.kos.entities.EntityResolverProvider
import com.kos.entities.domain.*
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupSource
import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.repository.GroupsState
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicGuildResolver
import com.kos.sources.wowforever.WowForeverGuildResolver
import com.kos.views.ViewsTestHelper.basicSimpleLolView
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.ViewsTestHelper.id
import com.kos.views.ViewsTestHelper.name
import com.kos.views.ViewsTestHelper.owner
import com.kos.views.ViewsTestHelper.published
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.mockito.Mockito.*
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ViewsEventServiceTest {
    private val riotClient = mock(RiotClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)

    @Nested
    inner class BehaviorOfCreateView {

        @Test
        fun `create view processing view to be created event stores an event`() {
            runBlocking {
                val viewsEventService = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState
                )

                assertEquals(
                    ViewCreatedEvent(id, name, owner, listOf(), published, Game.LOL, false, null),
                    viewsEventService.createView(
                        ViewToBeCreatedEvent(id, name, published, listOf(), Game.LOL, owner, false, null)
                    )
                )
            }
        }

        @Test
        fun `creating a view fails without creating it if its owner no longer exists`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val viewsEventService = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    viewsRepository = viewsRepository,
                    users = listOf()
                )

                assertFailsWith<ExpectedFailure> {
                    viewsEventService.createView(
                        ViewToBeCreatedEvent(id, name, published, listOf(), Game.LOL, owner, false, null)
                    )
                }

                assertNull(viewsRepository.get(id))
            }
        }

        @Test
        fun `creating a guild view of a guild already tracked by blizzard id fails without creating the view`() {
            runBlocking {
                val guildExtraArguments = WowExtraArguments(isGuild = true)
                `when`(blizzardClient.getForeverGuildRoster("eu", "method"))
                    .thenReturn(Either.Right(WowForeverGuildRoster(999, listOf())))
                val viewsRepository = ViewsInMemoryRepository()
                val trackedUnderOldName = Triple<Group, String, Game>(
                    WowForeverGuild("old-name", "eu", 999L), "existing-guild-view", Game.WOW_FOREVER
                )

                val viewsEventService = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    wowGuildsState = listOf(trackedUnderOldName),
                    viewsRepository = viewsRepository
                )

                val failure = assertFailsWith<ExpectedFailure> {
                    viewsEventService.createView(
                        ViewToBeCreatedEvent(
                            id, name, published, listOf(WowForeverEntityRequest(name = "method", region = "eu")),
                            Game.WOW_FOREVER, owner, false, guildExtraArguments
                        )
                    )
                }

                assertTrue(failure.message!!.contains("existing-guild-view"))
                assertNull(viewsRepository.get(id))
            }
        }

        @Test
        fun `creating a wow forever guild view tracks every roster member, reusing tracked ones by blizzard id`() {
            runBlocking {
                val guildExtraArguments = WowExtraArguments(isGuild = true)
                val tracked = WowForeverEntity(10, "oldname", "oldsurname", "eu", 1)
                `when`(blizzardClient.getForeverGuildRoster("eu", "tsalab")).thenReturn(
                    Either.Right(
                        WowForeverGuildRoster(
                            104078,
                            listOf(
                                WowForeverGuildMember(1, "Sanxei", "Zugzug", 60),
                                WowForeverGuildMember(2, "Eredeth", "Why", 60)
                            )
                        )
                    )
                )

                val viewsEventService = createService(
                    ViewsState(listOf(), listOf()),
                    EntitiesState(listOf(), listOf(), listOf(), listOf(tracked))
                )

                val created = viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        id, "TSALAB roster", published,
                        listOf(WowForeverEntityRequest(name = "tsalab", region = "eu")),
                        Game.WOW_FOREVER, owner, false, guildExtraArguments
                    )
                )

                assertEquals(2, created.entities.size)
                assertTrue(tracked.id in created.entities)
                verify(blizzardClient, never()).getForeverProfile(any(), any(), any())
            }
        }

        @Test
        fun `creating a second view for an already-tracked wow forever guild resolves the roster again and fails`() {
            runBlocking {
                val guildExtraArguments = WowExtraArguments(isGuild = true)
                val guildRequest = WowForeverEntityRequest(name = "tsalab", region = "eu")
                `when`(blizzardClient.getForeverGuildRoster("eu", "tsalab")).thenReturn(
                    Either.Right(
                        WowForeverGuildRoster(
                            104078,
                            listOf(WowForeverGuildMember(1, "Sanxei", "Zugzug", 60))
                        )
                    )
                )
                val viewsRepository = ViewsInMemoryRepository()

                val viewsEventService =
                    createService(ViewsState(listOf(), listOf()), emptyEntitiesState, viewsRepository = viewsRepository)

                viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        "first",
                        "TSALAB roster",
                        published,
                        listOf(guildRequest),
                        Game.WOW_FOREVER,
                        owner,
                        false,
                        guildExtraArguments
                    )
                )
                assertFailsWith<ExpectedFailure> {
                    viewsEventService.createView(
                        ViewToBeCreatedEvent(
                            "second",
                            "TSALAB roster copy",
                            published,
                            listOf(guildRequest),
                            Game.WOW_FOREVER,
                            owner,
                            false,
                            guildExtraArguments
                        )
                    )
                }

                assertNull(viewsRepository.get("second"))
                verify(blizzardClient, times(2)).getForeverGuildRoster("eu", "tsalab")
            }
        }
    }

    @Nested
    inner class BehaviorOfEditView {

        @Test
        fun `editing a lol view processing view to be edited stores an event`() {
            runBlocking {
                val viewsEventService = createService(
                    ViewsState(
                        listOf(basicSimpleLolView),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState
                )

                val newName = "new-name"
                assertEquals(
                    ViewEditedEvent(id, newName, listOf(), published, Game.LOL, false),
                    viewsEventService.editView(ViewToBeEditedEvent(id, newName, published, listOf(), Game.LOL, false))
                )
            }
        }

        @Test
        fun `editing a view processing view to be edited, an event is stored with the actual characters of the view`() {
            runBlocking {
                val request1 = WowEntityRequest("a", "r", "r")
                val request2 = WowEntityRequest("b", "r", "r")
                val request3 = WowEntityRequest("c", "r", "r")
                val request4 = WowEntityRequest("d", "r", "r")

                `when`(blizzardClient.getRetailProfile(request1.region, request1.realm, request1.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request1))
                `when`(blizzardClient.getRetailProfile(request2.region, request2.realm, request2.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request2))
                `when`(blizzardClient.getRetailProfile(request3.region, request3.realm, request3.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request3))
                `when`(blizzardClient.getRetailProfile(request4.region, request4.realm, request4.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request4))

                val viewsEventService = createService(
                    ViewsState(
                        listOf(basicSimpleWowView.copy(entitiesIds = listOf(1))),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    EntitiesState(
                        listOf(basicWowEntity, basicWowEntity2),
                        listOf(),
                        listOf()
                    )
                )

                assertEquals(
                    ViewEditedEvent(id, name, listOf(3, 4, 5, 6), published, Game.WOW, false),
                    viewsEventService.editView(
                        ViewToBeEditedEvent(
                            id,
                            name,
                            published,
                            listOf(request1, request2, request3, request4),
                            Game.WOW,
                            false
                        )
                    )
                )
            }
        }

        @Test
        fun `editing a lol view processing view to be edited, an event is stored with the actual characters of the view`() {
            runBlocking {
                val charactersRequest = (3..6).map { LolEntityRequest(it.toString(), it.toString()) }

                val viewsEventService = createService(
                    ViewsState(
                        listOf(basicSimpleLolView.copy(entitiesIds = listOf(1))),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    EntitiesState(
                        listOf(),
                        listOf(),
                        listOf(basicLolEntity, basicLolEntity2)
                    )
                )

                `when`(riotClient.getPUUIDByRiotId(anyString(), anyString())).thenAnswer { invocation ->
                    val name = invocation.getArgument<String>(0)
                    val tag = invocation.getArgument<String>(1)
                    Either.Right(UUID.randomUUID().toString())
                }

                `when`(riotClient.getSummonerByPuuid(anyString())).thenAnswer { invocation ->
                    val puuid = invocation.getArgument<String>(0)
                    Either.Right(
                        LolSummoner(puuid, 10, 200)
                    )
                }

                assertEquals(
                    ViewEditedEvent(id, name, listOf(3, 4, 5, 6), published, Game.LOL, false),
                    viewsEventService.editView(
                        ViewToBeEditedEvent(id, name, published, charactersRequest, Game.LOL, false)
                    )
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfPatchView {
        @Test
        fun `patching a lol view processing event stores an event`() {
            runBlocking {
                val charactersRequest = (3..6).map { LolEntityRequest(it.toString(), it.toString()) }

                val viewsEventService = createService(
                    ViewsState(
                        listOf(basicSimpleLolView.copy(entitiesIds = listOf(1))),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState
                )

                `when`(riotClient.getPUUIDByRiotId(anyString(), anyString())).thenAnswer { invocation ->
                    val name = invocation.getArgument<String>(0)
                    val tag = invocation.getArgument<String>(1)
                    Either.Right(UUID.randomUUID().toString())
                }

                `when`(riotClient.getSummonerByPuuid(anyString())).thenAnswer { invocation ->
                    val puuid = invocation.getArgument<String>(0)
                    Either.Right(
                        LolSummoner(puuid, 10, 200)
                    )
                }

                assertEquals(
                    ViewPatchedEvent(id, null, listOf(1, 2, 3, 4), null, Game.LOL, false),
                    viewsEventService.patchView(
                        ViewToBePatchedEvent(id, null, null, charactersRequest, Game.LOL, false)
                    )
                )
            }
        }

        @Test
        fun `patching a wow view processing event stores an event`() {
            runBlocking {

                val request1 = WowEntityRequest("a", "r", "r")
                val request2 = WowEntityRequest("b", "r", "r")
                val request3 = WowEntityRequest("c", "r", "r")
                val request4 = WowEntityRequest("d", "r", "r")

                `when`(blizzardClient.getRetailProfile(request1.region, request1.realm, request1.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request1))
                `when`(blizzardClient.getRetailProfile(request2.region, request2.realm, request2.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request2))
                `when`(blizzardClient.getRetailProfile(request3.region, request3.realm, request3.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request3))
                `when`(blizzardClient.getRetailProfile(request4.region, request4.realm, request4.name))
                    .thenReturn(BlizzardMockHelper.getCharacterProfile(request4))

                val viewsEventService = createService(
                    ViewsState(
                        listOf(basicSimpleWowView.copy(entitiesIds = listOf(1))),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState
                )

                val charactersRequest = listOf(request1, request2, request3, request4)

                assertEquals(
                    ViewPatchedEvent(id, null, listOf(1, 2, 3, 4), null, Game.WOW, false),
                    viewsEventService.patchView(
                        ViewToBePatchedEvent(id, null, null, charactersRequest, Game.WOW, false)
                    )
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfUncheckedEntities {
        private val checked = WowEntityRequest("a", "r", "r")
        private val unchecked = WowEntityRequest("b", "r", "r")

        private suspend fun blizzardChecksOnlyTheFirst() {
            `when`(blizzardClient.getRetailProfile(checked.region, checked.realm, checked.name))
                .thenReturn(BlizzardMockHelper.getCharacterProfile(checked))
            `when`(blizzardClient.getRetailProfile(unchecked.region, unchecked.realm, unchecked.name))
                .thenReturn(Either.Left(TimeoutError("blizzard timed out")))
        }

        @Test
        fun `a created view leaves out the characters that could not be checked and reports them`() {
            runBlocking {
                blizzardChecksOnlyTheFirst()
                val viewsEventService = createService(ViewsState(listOf(), listOf()), emptyEntitiesState)

                assertEquals(
                    ViewCreatedEvent(id, name, owner, listOf(1), published, Game.WOW, false, null, listOf(unchecked)),
                    viewsEventService.createView(
                        ViewToBeCreatedEvent(
                            id,
                            name,
                            published,
                            listOf(checked, unchecked),
                            Game.WOW,
                            owner,
                            false,
                            null
                        )
                    )
                )
            }
        }

        @Test
        fun `an edited view leaves out the characters that could not be checked and reports them`() {
            runBlocking {
                blizzardChecksOnlyTheFirst()
                val viewsEventService = createService(
                    ViewsState(listOf(basicSimpleWowView.copy(entitiesIds = listOf())), listOf()),
                    emptyEntitiesState
                )

                assertEquals(
                    ViewEditedEvent(id, name, listOf(1), published, Game.WOW, false, listOf(unchecked)),
                    viewsEventService.editView(
                        ViewToBeEditedEvent(id, name, published, listOf(checked, unchecked), Game.WOW, false)
                    )
                )
            }
        }

        @Test
        fun `a patched view leaves out the characters that could not be checked and reports them`() {
            runBlocking {
                blizzardChecksOnlyTheFirst()
                val viewsEventService = createService(
                    ViewsState(listOf(basicSimpleWowView.copy(entitiesIds = listOf())), listOf()),
                    emptyEntitiesState
                )

                assertEquals(
                    ViewPatchedEvent(id, null, listOf(1), null, Game.WOW, false, listOf(unchecked)),
                    viewsEventService.patchView(
                        ViewToBePatchedEvent(id, null, null, listOf(checked, unchecked), Game.WOW, false)
                    )
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfWowClassicModes {
        private val request = WowEntityRequest("kakarona", "eu", "zuljin")

        private suspend fun blizzardKnowsTheCharacterIn(mode: WowClassicMode) {
            `when`(blizzardClient.getClassicProfile(mode, request.region, request.realm, request.name))
                .thenReturn(BlizzardMockHelper.getCharacterProfile(request))
        }

        @Test
        fun `creating a wow classic view resolves its characters in the view's mode`() {
            runBlocking {
                blizzardKnowsTheCharacterIn(WowClassicMode.ANNIVERSARY)
                val viewsEventService = createService(ViewsState(listOf(), listOf()), emptyEntitiesState)
                val extraArguments = WowClassicExtraArguments(WowClassicMode.ANNIVERSARY)

                val created = viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        id,
                        name,
                        published,
                        listOf(request),
                        Game.WOW_CLASSIC,
                        owner,
                        false,
                        extraArguments
                    )
                )

                assertEquals(listOf(1L), created.entities)
                assertEquals(extraArguments, created.extraArguments)
                verify(blizzardClient).getClassicProfile(
                    WowClassicMode.ANNIVERSARY,
                    request.region,
                    request.realm,
                    request.name
                )
            }
        }

        @Test
        fun `the view's mode overrides the mode sent with the characters`() {
            runBlocking {
                blizzardKnowsTheCharacterIn(WowClassicMode.ERA)
                val viewsEventService = createService(ViewsState(listOf(), listOf()), emptyEntitiesState)

                val created = viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        id, name, published, listOf(request.copy(mode = WowClassicMode.ANNIVERSARY)), Game.WOW_CLASSIC,
                        owner, false, WowClassicExtraArguments(WowClassicMode.ERA)
                    )
                )

                assertEquals(listOf(1L), created.entities)
                verify(blizzardClient, never()).getClassicProfile(
                    WowClassicMode.ANNIVERSARY,
                    request.region,
                    request.realm,
                    request.name
                )
            }
        }

        @Test
        fun `editing and patching a wow classic view resolve its characters in the stored view's mode`() {
            runBlocking {
                blizzardKnowsTheCharacterIn(WowClassicMode.ANNIVERSARY)
                val classicView = basicSimpleWowView.copy(
                    game = Game.WOW_CLASSIC,
                    entitiesIds = listOf(),
                    extraArguments = WowClassicExtraArguments(WowClassicMode.ANNIVERSARY)
                )
                val viewsEventService = createService(ViewsState(listOf(classicView), listOf()), emptyEntitiesState)

                val edited = viewsEventService.editView(
                    ViewToBeEditedEvent(id, name, published, listOf(request), Game.WOW_CLASSIC, false)
                )
                val patched = viewsEventService.patchView(
                    ViewToBePatchedEvent(id, null, null, listOf(request), Game.WOW_CLASSIC, false)
                )

                assertEquals(listOf(1L), edited.entities)
                assertEquals(listOf(1L), patched.entities)
                verify(blizzardClient).getClassicProfile(
                    WowClassicMode.ANNIVERSARY,
                    request.region,
                    request.realm,
                    request.name
                )
            }
        }

        @Test
        fun `a hardcore view gets the character that now has the name while other views keep the old one`() {
            runBlocking {
                val mode = WowClassicMode.ERA_HARDCORE
                `when`(blizzardClient.getClassicProfile(mode, request.region, request.realm, request.name))
                    .thenReturn(
                        Either.Right(
                            BlizzardMockHelper.getCharacterProfile(request).getOrNull()!!.copy(id = 999)
                        )
                    )
                val oldPepe = WowEntity(1, request.name, request.region, request.realm, 12345, mode)
                val oldView = basicSimpleWowView.copy(
                    id = "old-view",
                    game = Game.WOW_CLASSIC,
                    entitiesIds = listOf(oldPepe.id),
                    extraArguments = WowClassicExtraArguments(mode)
                )
                val viewsEventService = createService(
                    ViewsState(listOf(oldView), listOf()),
                    EntitiesState(listOf(), listOf(oldPepe), listOf())
                )

                val created = viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        id, name, published, listOf(request), Game.WOW_CLASSIC, owner, false,
                        WowClassicExtraArguments(mode)
                    )
                )

                assertEquals(listOf(2L), created.entities)
            }
        }

        @Test
        fun `creating a wow classic guild view fetches the roster and its members in the view's mode`() {
            runBlocking {
                val mode = WowClassicMode.ERA_HARDCORE
                `when`(blizzardClient.getClassicGuildRoster(mode, "eu", "zuljin", "guild"))
                    .thenReturn(
                        Either.Right(
                            GetWowRosterResponse(
                                listOf(WowMemberResponse(WowCharacterResponse(request.name, 60))),
                                WowGuildResponse(999)
                            ).toGuildRoster()
                        )
                    )
                blizzardKnowsTheCharacterIn(mode)
                val viewsEventService = createService(ViewsState(listOf(), listOf()), emptyEntitiesState)

                val created = viewsEventService.createView(
                    ViewToBeCreatedEvent(
                        id, name, published, listOf(WowEntityRequest("guild", "eu", "zuljin")), Game.WOW_CLASSIC,
                        owner, false, WowClassicExtraArguments(mode, isGuild = true)
                    )
                )

                assertEquals(listOf(1L), created.entities)
            }
        }
    }

    @Nested
    inner class BehaviorOfDeleteView {
        @Test
        fun `a deleted view keeps who owned it`() {
            runBlocking {
                val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))
                val viewsEventService = createService(ViewsState(listOf(sharedView), listOf()), emptyEntitiesState)

                val deleted = viewsEventService.deleteView(
                    ViewToBeDeletedEvent(
                        sharedView.id, sharedView.name, sharedView.owners, sharedView.entitiesIds,
                        sharedView.published, sharedView.game, sharedView.featured
                    )
                )

                assertEquals(listOf(owner, "sanxei"), deleted.owners)
            }
        }
    }

    @Nested
    inner class BehaviorOfJoinAndLeaveView {
        private val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))

        @Test
        fun `joining a view makes the user one more of its owners`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val viewsEventService = createService(
                    ViewsState(listOf(basicSimpleWowView), listOf()),
                    emptyEntitiesState,
                    viewsRepository = viewsRepository
                )

                val joined = viewsEventService.joinView(ViewOwnerToBeJoinedEvent(id, "sanxei"))

                assertEquals(ViewOwnerJoinedEvent(id, "sanxei"), joined)
                assertEquals(listOf(owner, "sanxei"), viewsRepository.get(id)?.owners)
            }
        }

        @Test
        fun `joining a view by invitation keeps who invited the user`() {
            runBlocking {
                val viewsEventService = createService(ViewsState(listOf(basicSimpleWowView), listOf()), emptyEntitiesState)

                val joined = viewsEventService.joinView(ViewOwnerToBeJoinedEvent(id, "sanxei", invitedBy = owner))

                assertEquals(ViewOwnerJoinedEvent(id, "sanxei", invitedBy = owner), joined)
            }
        }

        @Test
        fun `joining a view that no longer exists fails`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val viewsEventService =
                    createService(ViewsState(listOf(), listOf()), emptyEntitiesState, viewsRepository = viewsRepository)

                assertFailsWith<ExpectedFailure> {
                    viewsEventService.joinView(ViewOwnerToBeJoinedEvent(id, "sanxei"))
                }
                assertNull(viewsRepository.get(id))
            }
        }

        @Test
        fun `joining a view fails without changing its owners if the user no longer exists`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val viewsEventService = createService(
                    ViewsState(listOf(basicSimpleWowView), listOf()),
                    emptyEntitiesState,
                    viewsRepository = viewsRepository,
                    users = listOf(owner)
                )

                assertFailsWith<ExpectedFailure> {
                    viewsEventService.joinView(ViewOwnerToBeJoinedEvent(id, "sanxei"))
                }

                assertEquals(listOf(owner), viewsRepository.get(id)?.owners)
            }
        }

        @Test
        fun `leaving a view that has other owners keeps it for them`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val viewsEventService = createService(
                    ViewsState(listOf(sharedView), listOf()), emptyEntitiesState, viewsRepository = viewsRepository
                )

                val left = viewsEventService.leaveView(ViewOwnerToBeLeftEvent(id, "sanxei"))

                assertEquals(ViewOwnerLeftEvent(id, "sanxei"), left)
                assertEquals(listOf(owner), viewsRepository.get(id)?.owners)
            }
        }

        @Test
        fun `the last owner leaving deletes the view`() {
            runBlocking {
                val viewsRepository = ViewsInMemoryRepository()
                val lastOwnersView = basicSimpleWowView.copy(entitiesIds = listOf(basicWowEntity.id))
                val viewsEventService = createService(
                    ViewsState(listOf(lastOwnersView), listOf(ViewEntity(basicWowEntity.id, id, null))),
                    emptyEntitiesState,
                    viewsRepository = viewsRepository
                )

                val left = viewsEventService.leaveView(ViewOwnerToBeLeftEvent(id, owner))

                assertEquals(
                    ViewDeletedEvent(
                        id, name, listOf(owner), listOf(basicWowEntity.id),
                        lastOwnersView.published, lastOwnersView.game, lastOwnersView.featured
                    ),
                    left
                )
                assertNull(viewsRepository.get(id))
            }
        }

        @Test
        fun `leaving a view that no longer exists fails`() {
            runBlocking {
                val viewsEventService = createService(ViewsState(listOf(), listOf()), emptyEntitiesState)

                assertFailsWith<ExpectedFailure> {
                    viewsEventService.leaveView(ViewOwnerToBeLeftEvent(id, owner))
                }
            }
        }
    }

    private suspend fun createService(
        viewsState: ViewsState,
        entitiesState: EntitiesState,
        wowGuildsState: List<Triple<Group, String, Game>> = listOf(),
        viewsRepository: ViewsInMemoryRepository = ViewsInMemoryRepository(),
        users: List<String> = listOf(owner, "sanxei"),
    ): ViewsEventService {
        viewsRepository.withState(viewsState)
        val entitiesRepository = EntitiesInMemoryRepository()
            .withState(entitiesState)

        val wowGuildsRepository = WowGuildsInMemoryRepository()
            .withState(GroupsState(wowGuildsState))

        val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
        val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, WowSeasonInMemoryRepository())
        val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
        val wowClassicGuildResolver = WowClassicGuildResolver(entitiesRepository, blizzardClient, wowClassicResolver)
        val lolResolver = LolEntityResolver(entitiesRepository, riotClient)
        val wowForeverGuildResolver = WowForeverGuildResolver(entitiesRepository, blizzardClient)

        val entitiesResolver = EntityResolverProvider(
            wowResolver = wowResolver,
            wowClassicResolver = wowClassicResolver,
            lolResolver = lolResolver,
            wowForeverResolver = mock()
        )

        val groupsService = GroupsService(
            wowGuildsRepository,
            mapOf(
                Game.WOW to GroupSource(wowGuildResolver, mock()),
                Game.WOW_CLASSIC to GroupSource(wowClassicGuildResolver, mock()),
                Game.WOW_FOREVER to GroupSource(wowForeverGuildResolver, mock())
            )
        )

        val entitiesService = EntitiesService(entitiesRepository, entitiesResolver, mock(), mock(), mock())

        val credentialsService = createCredentialsService(
            CredentialsInMemoryRepository().withState(CredentialsRepositoryState(users.map { Credentials(it, "hash") }))
        )

        return ViewsEventService(viewsRepository, entitiesService, groupsService, credentialsService)
    }
}
