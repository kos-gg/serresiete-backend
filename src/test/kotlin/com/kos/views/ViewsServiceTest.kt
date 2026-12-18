package com.kos.views

import arrow.core.Either
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.riot.RiotClient
import com.kos.common.error.*
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsService
import com.kos.credentials.CredentialsTestHelper.emptyCredentialsInitialState
import com.kos.credentials.CredentialsTestHelper.password
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.RiotMockHelper.anotherRiotData
import com.kos.datacache.RiotMockHelper.riotData
import com.kos.datacache.TestHelper.anotherLolDataCache
import com.kos.datacache.TestHelper.lolDataCache
import com.kos.datacache.domain.Data
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicLolEntity2
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequest2
import com.kos.entities.EntitiesTestHelper.emptyEntitiesState
import com.kos.entities.EntityResolverProvider
import com.kos.entities.domain.*
import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.entities.groups.repository.GroupsState
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.roles.Role
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.views.ViewsTestHelper.basicSimpleGameViews
import com.kos.views.ViewsTestHelper.basicSimpleLolView
import com.kos.views.ViewsTestHelper.basicSimpleLolViews
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.ViewsTestHelper.id
import com.kos.views.ViewsTestHelper.name
import com.kos.views.ViewsTestHelper.owner
import com.kos.views.ViewsTestHelper.published
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsRepository
import com.kos.views.repository.ViewsState
import io.mockk.InternalPlatformDsl.toStr
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.mockito.Mockito.mock
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

//TODO: Add testing for:
//TODO: getData when view is from WOW
//TODO: getData when view is from LOL

class ViewsServiceTest {
    private val riotClient = mock(RiotClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)

    private val defaultCredentialsState = CredentialsRepositoryState(
        listOf(Credentials(owner, password)),
        mapOf(owner to listOf(Role.USER))
    )

    @Nested
    inner class BehaviorOfGetViews {
        @Test
        fun `i can get own views with a query, paginated and with metadata`() {
            runBlocking {
                val myViews = (1..3).map { basicSimpleWowView.copy(id = "own-$it") }
                val (_, viewsService) = createService(
                    ViewsState(myViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                val result = viewsService.getOwnViews(owner, GetViewsQuery(null, false, 1, 2, true))

                assertEquals(myViews.take(2), result.second)
                assertEquals(3, result.first.totalCount)
            }
        }

        @Test
        fun `i can get views returns only one view since the limit is 1`() {
            runBlocking {
                val limit = 1

                val (_, viewsService) = createService(
                    ViewsState(basicSimpleGameViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )
                assertEquals(
                    limit,
                    viewsService.getViews(GetViewsQuery(Game.WOW, false, null, limit, true)).second.size
                )
            }
        }

        @Test
        fun `i can get views returns empty since the page and limit goes beyond actual rows in database`() {
            runBlocking {
                val page = 2
                val limit = 10

                val (_, viewsService) = createService(
                    ViewsState(basicSimpleGameViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )
                assertEquals(
                    0,
                    viewsService.getViews(GetViewsQuery(Game.WOW, false, page, limit, true)).second.size
                )
            }
        }

        @Test
        fun `i can get views without metadata, and totalCount is not computed`() {
            runBlocking {
                val (_, viewsService) = createService(
                    ViewsState(basicSimpleGameViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                val views = viewsService.getViews(GetViewsQuery(Game.WOW, false, null, null, false))

                assertEquals(null, views.first.totalCount)
            }
        }

        @Test
        fun `i can get a simple view`() {
            runBlocking {
                val (_, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleWowView),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertEquals(basicSimpleWowView, viewsService.getSimple("1"))
            }
        }

        @Test
        fun `i can get views of a game`() {
            runBlocking {
                val (_, viewsService) = createService(
                    ViewsState(basicSimpleGameViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertEquals(
                    basicSimpleLolViews,
                    viewsService.getViews(GetViewsQuery(Game.LOL, false, null, null, true)).second
                )
            }
        }

        @Test
        fun `i can get views returns only wow featured views`() {
            runBlocking {
                val (_, viewsService) = createService(
                    ViewsState(basicSimpleGameViews, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertEquals(
                    listOf(basicSimpleWowView.copy(id = "3", featured = true)),
                    viewsService.getViews(GetViewsQuery(Game.WOW, true, null, null, true)).second
                )
            }
        }

        @Test
        fun `i can get view with alias of entities`() {
            runBlocking {
                val lolEntities = listOf(basicLolEntity, basicLolEntity2)
                val alias = "kako"
                val viewEntityOne = ViewEntity(basicLolEntity.id, basicSimpleLolView.id, alias)
                val viewEntityTwo = ViewEntity(basicLolEntity2.id, basicSimpleLolView.id, null)
                val (_, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleLolView.copy(entitiesIds = lolEntities.map { it.id })),
                        listOf(viewEntityOne, viewEntityTwo)
                    ),
                    EntitiesState(listOf(), listOf(), lolEntities),
                    listOf(),
                    defaultCredentialsState,
                )
                val view = viewsService.get(basicSimpleLolView.id)

                assertEquals(listOf(alias, null), view?.entities?.map { it.alias })
            }
        }

        @Test
        fun `i can get a guild view with its extra arguments`() {
            runBlocking {
                val guildView = basicSimpleWowView.copy(extraArguments = WowExtraArguments(isGuild = true))
                val (_, viewsService) = createService(
                    ViewsState(listOf(guildView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState,
                )

                assertEquals(WowExtraArguments(isGuild = true), viewsService.get(guildView.id)?.extraArguments)
            }
        }
    }

    @Nested
    inner class BehaviorOfCreate {

        @Test
        fun `create a wow view stores a create view event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState,
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_CREATED)
                    assertTrue(it.resourceId.orEmpty().matches(Regex("[a-zA-Z0-9]{8}")), it.resourceId)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    name,
                    published,
                    listOf(),
                    Game.WOW, false
                )
            }
        }

        @Test
        fun `create a lol view stores a create view event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState,
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.LOL, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_CREATED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    name,
                    published,
                    listOf(),
                    Game.LOL,
                    false
                )
            }
        }

        @Test
        fun `create a lol view with some characters stores a create view event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                val charactersRequest = (1..10).map { LolEntityRequest(it.toString(), it.toString()) }

                viewsService.create(
                    owner,
                    ViewRequest(name, published, charactersRequest, Game.LOL, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_CREATED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    name,
                    published,
                    charactersRequest,
                    Game.LOL, false
                )

            }
        }

        @Test
        fun `trying to exceed the maximum number of views allowed for a game does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView, basicSimpleLolView.copy(id = "2")), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.LOL, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is TooMuchViews)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `reaching the maximum number of views for one game still allows creating a view of another game`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView, basicSimpleLolView.copy(id = "2")), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_CREATED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(eventStore, name, published, listOf(), Game.WOW, false)
            }
        }

        @Test
        fun `create a lol view with too many characters does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                val charactersRequest = (1..11).map { LolEntityRequest(it.toString(), it.toString()) }

                viewsService.create(owner, ViewRequest(name, published, charactersRequest, Game.WOW, false)).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is TooMuchEntities)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow forever view with an entity outside the blizzard regions does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(WowForeverEntityRequest("sanxei", "tarde", "attacker.com#")),
                        Game.WOW_FOREVER,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(InvalidRegion, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a view with an alias longer than 48 characters does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(LolEntityRequest("kako", "EUW", "a".repeat(49))),
                        Game.LOL,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(AliasTooLong, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a view with a 48 characters alias stores a create view event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )
                val entities = listOf(LolEntityRequest("kako", "EUW", "a".repeat(48)))

                viewsService.create(owner, ViewRequest(name, published, entities, Game.LOL, false))
                    .onRight { assertOperation(it, EventType.VIEW_TO_BE_CREATED) }
                    .onLeft { fail(it.toStr()) }

                assertEventStoredCorrectly(eventStore, name, published, entities, Game.LOL, false)
            }
        }

        @Test
        fun `creating a view validates the trimmed alias of a normalized request`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )
                val request = ViewRequest(
                    name, published, listOf(LolEntityRequest("kako", "EUW", "  ${"a".repeat(48)}  ")), Game.LOL, false
                ).normalized()

                viewsService.create(owner, request)
                    .onRight { assertOperation(it, EventType.VIEW_TO_BE_CREATED) }
                    .onLeft { fail(it.toStr()) }

                assertEventStoredCorrectly(
                    eventStore,
                    name,
                    published,
                    listOf(LolEntityRequest("kako", "EUW", "a".repeat(48))),
                    Game.LOL,
                    false
                )
            }
        }

        @Test
        fun `creating a wow forever guild view by name and region stores a create view event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(WowForeverEntityRequest(name = "tsalab", region = "eu")),
                        Game.WOW_FOREVER,
                        false,
                        WowExtraArguments(isGuild = true)
                    )
                ).onLeft { fail(it.toString()) }

                assertEquals(1, eventStore.getEvents(null).toList().size)
            }
        }

        @Test
        fun `creating a wow forever guild view with a surname does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(WowForeverEntityRequest("tsalab", "zugzug", "eu")),
                        Game.WOW_FOREVER,
                        false,
                        WowExtraArguments(isGuild = true)
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(GuildSurnameNotAllowed, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow forever guild view with more than one entity does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(
                            WowForeverEntityRequest(name = "tsalab", region = "eu"),
                            WowForeverEntityRequest(name = "other", region = "eu")
                        ),
                        Game.WOW_FOREVER,
                        false,
                        WowExtraArguments(isGuild = true)
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(GuildViewMoreThanOneEntity, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow forever character view with a character without surname does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(WowForeverEntityRequest(name = "sanxei", region = "eu")),
                        Game.WOW_FOREVER,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(MissingSurname, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a lol view with a wow entity does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(WowEntityRequest("kakarona", "eu", "zuljin")), Game.LOL, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is EntitiesDoNotMatchGame)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow classic view without a mode does not store an event`() {
            runBlocking {
                listOf(
                    null,
                    WowExtraArguments(isGuild = false),
                    WowClassicExtraArguments(WowClassicMode.DEFAULT)
                ).forEach { extraArguments ->
                    val (eventStore, viewsService) = createService(
                        ViewsState(listOf(), listOf()),
                        emptyEntitiesState,
                        listOf(),
                        defaultCredentialsState
                    )

                    viewsService.create(
                        owner,
                        ViewRequest(name, published, listOf(basicWowRequest), Game.WOW_CLASSIC, false, extraArguments)
                    ).onRight { fail() }.onLeft { assertEquals(ClassicModeRequired, it) }

                    assertNoEventsStored(eventStore)
                }
            }
        }

        @Test
        fun `creating a wow classic view with a mode stores an event carrying the mode`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )
                val extraArguments = WowClassicExtraArguments(WowClassicMode.ANNIVERSARY)

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(basicWowRequest), Game.WOW_CLASSIC, false, extraArguments)
                ).onLeft { fail(it.toString()) }

                val event = eventStore.getEvents(null).toList().single().event.eventData as ViewToBeCreatedEvent
                assertEquals(extraArguments, event.extraArguments)
            }
        }

        @Test
        fun `creating a wow classic guild view with more than one entity does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(basicWowRequest, basicWowRequest2),
                        Game.WOW_CLASSIC,
                        false,
                        WowClassicExtraArguments(WowClassicMode.ERA, isGuild = true)
                    )
                ).onRight { fail() }.onLeft { assertEquals(GuildViewMoreThanOneEntity, it) }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow view with wow classic extra arguments does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(
                        name,
                        published,
                        listOf(basicWowRequest),
                        Game.WOW,
                        false,
                        WowClassicExtraArguments(WowClassicMode.ERA)
                    )
                ).onRight { fail() }.onLeft { assertEquals(ExtraArgumentsWrongType, it) }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a wow classic view with a lol entity does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(LolEntityRequest("sanxei", "EUW")), Game.WOW_CLASSIC, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is EntitiesDoNotMatchGame)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `admins can create a huge amount of views and an event gets stored`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState((1..100).map {
                        SimpleView(
                            it.toStr(),
                            it.toStr(),
                            listOf(owner),
                            true,
                            listOf(),
                            Game.WOW,
                            false
                        )
                    }, listOf()),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(
                        listOf(Credentials(owner, password)),
                        mapOf(owner to listOf(Role.ADMIN))
                    )
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_CREATED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    name,
                    published,
                    listOf(),
                    Game.WOW, false
                )
            }
        }

        @Test
        fun `user without role trying to create a view does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf()))
                )

                viewsService.create(
                    owner,
                    ViewRequest(name, published, listOf(), Game.WOW, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is UserWithoutRoles)
                }

                assertNoEventsStored(eventStore)
            }
        }
    }

    @Nested
    inner class BehaviorOfCreateGuildViews {
        private val method = WowGuild("method", "twisting-nether", "eu", 999)
        private val methodRequest = WowEntityRequest("Method", "EU", "Twisting-Nether")

        private suspend fun createGuildView(
            request: ViewRequest,
            groupsState: GroupsState = GroupsState(listOf()),
            viewsState: ViewsState = ViewsState(listOf(), listOf())
        ): Pair<EventStore, Either<CreateViewError, Operation>> {
            val (eventStore, viewsService) = createService(
                viewsState,
                emptyEntitiesState,
                listOf(),
                defaultCredentialsState,
                groupsState
            )
            return eventStore to viewsService.create(owner, request)
        }

        private fun wowGuildViewRequest(published: Boolean = true) =
            ViewRequest(name, published, listOf(methodRequest), Game.WOW, false, WowExtraArguments(isGuild = true))

        @Test
        fun `creating an unpublished guild view does not store an event`() {
            runBlocking {
                val (eventStore, result) = createGuildView(wowGuildViewRequest(published = false))

                assertEquals(Either.Left(GuildViewMustBePublished), result)
                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating an unpublished guild view of an already tracked guild fails for being unpublished`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(published = false),
                    GroupsState(listOf(Triple(method, "other-users-view", Game.WOW)))
                )

                assertEquals(Either.Left(GuildViewMustBePublished), result)
                assertNoEventsStored(eventStore)
            }
        }

        private fun guildView(id: String, game: Game, owners: List<String> = listOf("other-user")) =
            basicSimpleWowView.copy(
                id = id,
                owners = owners,
                game = game,
                extraArguments = WowExtraArguments(isGuild = true)
            )

        private suspend fun assertJoined(
            eventStore: EventStore,
            result: Either<CreateViewError, Operation>,
            viewId: String
        ) {
            assertEquals(viewId, result.getOrNull()?.resourceId)
            assertOperation(result.getOrNull()!!, EventType.VIEW_OWNER_TO_BE_JOINED)
            assertEventStoredCorrectly(eventStore, ViewOwnerToBeJoinedEvent(viewId, owner))
        }

        @Test
        fun `creating a guild view of a guild already tracked joins that view as one more owner`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(),
                    GroupsState(listOf(Triple(method, "other-users-view", Game.WOW))),
                    ViewsState(listOf(guildView("other-users-view", Game.WOW)), listOf())
                )

                assertJoined(eventStore, result, "other-users-view")
            }
        }

        @Test
        fun `joining a guild view counts towards the maximum number of views`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(),
                    GroupsState(listOf(Triple(method, "other-users-view", Game.WOW))),
                    ViewsState(
                        listOf(
                            guildView("other-users-view", Game.WOW),
                            basicSimpleWowView.copy(id = "mine-1"),
                            basicSimpleWowView.copy(id = "mine-2")
                        ),
                        listOf()
                    )
                )

                assertEquals(Either.Left(TooMuchViews), result)
                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a guild view whose view the user already owns fails with that view`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(),
                    GroupsState(listOf(Triple(method, "shared-view", Game.WOW))),
                    ViewsState(
                        listOf(guildView("shared-view", Game.WOW, owners = listOf("other-user", owner))),
                        listOf()
                    )
                )

                assertEquals(Either.Left(AlreadyViewOwner("shared-view")), result)
                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `a user at the maximum number of views who already owns the guild's view is told they own it`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(),
                    GroupsState(listOf(Triple(method, "shared-view", Game.WOW))),
                    ViewsState(
                        listOf(
                            guildView("shared-view", Game.WOW, owners = listOf("other-user", owner)),
                            basicSimpleWowView.copy(id = "mine-1")
                        ),
                        listOf()
                    )
                )

                assertEquals(Either.Left(AlreadyViewOwner("shared-view")), result)
                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `creating a guild view of a guild tracked in another game stores an event`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    wowGuildViewRequest(),
                    GroupsState(listOf(Triple(method, "classic-view", Game.WOW_CLASSIC)))
                )

                result.onLeft { fail(it.toString()) }
                assertEquals(1, eventStore.getEvents(null).toList().size)
            }
        }

        @Test
        fun `creating a wow classic guild view of a guild tracked in the same mode joins the tracking view`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    classicGuildViewRequest(WowClassicMode.ANNIVERSARY),
                    GroupsState(
                        listOf(
                            Triple(
                                method.copy(mode = WowClassicMode.ANNIVERSARY),
                                "anniversary-view",
                                Game.WOW_CLASSIC
                            )
                        )
                    ),
                    ViewsState(listOf(guildView("anniversary-view", Game.WOW_CLASSIC)), listOf())
                )

                assertJoined(eventStore, result, "anniversary-view")
            }
        }

        @Test
        fun `creating a wow classic guild view of a guild tracked only in another mode stores an event`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    classicGuildViewRequest(WowClassicMode.ANNIVERSARY),
                    GroupsState(listOf(Triple(method.copy(mode = WowClassicMode.ERA), "era-view", Game.WOW_CLASSIC)))
                )

                result.onLeft { fail(it.toString()) }
                assertEquals(1, eventStore.getEvents(null).toList().size)
            }
        }

        private fun classicGuildViewRequest(mode: WowClassicMode) = ViewRequest(
            name,
            true,
            listOf(methodRequest),
            Game.WOW_CLASSIC,
            false,
            WowClassicExtraArguments(mode, isGuild = true)
        )

        @Test
        fun `creating a wow forever guild view of a tracked guild joins the tracking view`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    ViewRequest(
                        name,
                        true,
                        listOf(WowForeverEntityRequest(name = "TSALAB", region = "eu")),
                        Game.WOW_FOREVER,
                        false,
                        WowExtraArguments(isGuild = true)
                    ),
                    GroupsState(
                        listOf(
                            Triple(
                                WowForeverGuild("tsalab", "eu", 104078),
                                "forever-view",
                                Game.WOW_FOREVER
                            )
                        )
                    ),
                    ViewsState(listOf(guildView("forever-view", Game.WOW_FOREVER)), listOf())
                )

                assertJoined(eventStore, result, "forever-view")
            }
        }

        @Test
        fun `creating an unpublished character view stores an event`() {
            runBlocking {
                val (eventStore, result) = createGuildView(
                    ViewRequest(
                        name,
                        false,
                        listOf(methodRequest),
                        Game.WOW,
                        false,
                        WowExtraArguments(isGuild = false)
                    ),
                    GroupsState(listOf(Triple(method, "guild-view", Game.WOW)))
                )

                result.onLeft { fail(it.toString()) }
                assertEquals(1, eventStore.getEvents(null).toList().size)
            }
        }
    }

    @Nested
    inner class BehaviorOfEdit {

        @Test
        fun `editing a lol view stores an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleLolView),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                val newName = "new-name"
                viewsService.edit(
                    owner,
                    id,
                    ViewRequest(newName, published, listOf(), Game.LOL, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_EDITED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    ViewToBeEditedEvent(id, newName, published, listOf(), Game.LOL, false)
                )
            }
        }

        @Test
        fun `editing a lol view with too many characters does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleLolView),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )
                val charactersRequest = (1..11).map { LolEntityRequest(it.toString(), it.toString()) }

                viewsService.edit(
                    owner, id,
                    ViewRequest(name, published, charactersRequest, Game.LOL, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is TooMuchEntities)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `editing a lol view with a wow entity does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleLolView),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )

                viewsService.edit(
                    owner, id,
                    ViewRequest(name, published, listOf(WowEntityRequest("kakarona", "eu", "zuljin")), Game.LOL, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is EntitiesDoNotMatchGame)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `editing a wow view with more than one character stores an event`() {
            runBlocking {

                val request1 = WowEntityRequest("a", "eu", "r")
                val request2 = WowEntityRequest("b", "eu", "r")
                val request3 = WowEntityRequest("c", "eu", "r")
                val request4 = WowEntityRequest("d", "eu", "r")

                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleWowView),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                val charactersRequest = listOf(request1, request2, request3, request4)
                viewsService.edit(
                    owner,
                    id,
                    ViewRequest(name, published, charactersRequest, Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_EDITED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    ViewToBeEditedEvent(id, name, published, charactersRequest, Game.WOW, false)
                )

            }
        }

        @Test
        fun `editing a view with an alias longer than 48 characters does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.edit(
                    owner, id,
                    ViewRequest(
                        name,
                        published,
                        listOf(LolEntityRequest("kako", "EUW", "a".repeat(49))),
                        Game.LOL,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(AliasTooLong, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `editing a view with a 48 characters alias stores an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )
                val entities = listOf(LolEntityRequest("kako", "EUW", "a".repeat(48)))

                viewsService.edit(owner, id, ViewRequest(name, published, entities, Game.LOL, false))
                    .onRight { assertOperation(it, EventType.VIEW_TO_BE_EDITED) }
                    .onLeft { fail(it.toStr()) }

                assertEventStoredCorrectly(
                    eventStore,
                    ViewToBeEditedEvent(id, name, published, entities, Game.LOL, false)
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfDelete {
        private val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))

        @Test
        fun `an owner deleting a view leaves it`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(sharedView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertOperation(viewsService.delete(owner, sharedView), EventType.VIEW_OWNER_TO_BE_LEFT)
                assertEventStoredCorrectly(eventStore, ViewOwnerToBeLeftEvent(sharedView.id, owner))
            }
        }

        @Test
        fun `someone who is not an owner deleting a view deletes it for every owner`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(sharedView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertOperation(viewsService.delete("admin", sharedView), EventType.VIEW_TO_BE_DELETED)
                assertEquals(
                    ViewToBeDeletedEvent(
                        sharedView.id, sharedView.name, sharedView.owners, sharedView.entitiesIds,
                        sharedView.published, sharedView.game, sharedView.featured
                    ),
                    eventStore.getEvents(null).toList().single().event.eventData
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfDeleteGuildViews {
        private val sharedGuildView = basicSimpleWowView.copy(
            owners = listOf(owner, "sanxei"),
            extraArguments = WowExtraArguments(isGuild = true)
        )

        @Test
        fun `an owner deleting a guild view leaves it`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(sharedGuildView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertOperation(viewsService.delete(owner, sharedGuildView), EventType.VIEW_OWNER_TO_BE_LEFT)
                assertEventStoredCorrectly(eventStore, ViewOwnerToBeLeftEvent(sharedGuildView.id, owner))
            }
        }

        @Test
        fun `someone who is not an owner deleting a guild view deletes it for every owner`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(sharedGuildView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    emptyCredentialsInitialState
                )

                assertOperation(viewsService.delete("admin", sharedGuildView), EventType.VIEW_TO_BE_DELETED)
                assertEquals(
                    ViewToBeDeletedEvent(
                        sharedGuildView.id, sharedGuildView.name, sharedGuildView.owners, sharedGuildView.entitiesIds,
                        sharedGuildView.published, sharedGuildView.game, sharedGuildView.featured
                    ),
                    eventStore.getEvents(null).toList().single().event.eventData
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfPatch {
        @Test
        fun `patch a view stores an event`() {
            runBlocking {
                val patchedName = "new-name"

                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleWowView),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )

                viewsService.patch(
                    owner,
                    id,
                    ViewPatchRequest(patchedName, null, null, Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_PATCHED)
                }.onLeft {
                    fail(it.toStr())
                }

                assertEventStoredCorrectly(
                    eventStore,
                    ViewToBePatchedEvent(id, patchedName, null, null, Game.WOW, false)
                )
            }
        }

        @Test
        fun `trying to patch a view with too many characters fails without storing an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleWowView),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )

                val id = UUID.randomUUID().toString()

                val charactersRequest = (1..11).map { LolEntityRequest(it.toString(), it.toString()) }

                viewsService.patch(
                    owner,
                    id,
                    ViewPatchRequest(null, null, charactersRequest, Game.WOW, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is TooMuchEntities)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `patching a view with an alias longer than 48 characters does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.patch(
                    owner, id,
                    ViewPatchRequest(
                        null,
                        null,
                        listOf(LolEntityRequest("kako", "EUW", "a".repeat(49))),
                        Game.LOL,
                        null
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(AliasTooLong, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `patching a view with a 48 characters alias stores an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(basicSimpleLolView), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )
                val entities = listOf(LolEntityRequest("kako", "EUW", "a".repeat(48)))

                viewsService.patch(owner, id, ViewPatchRequest(null, null, entities, Game.LOL, null))
                    .onRight { assertOperation(it, EventType.VIEW_TO_BE_PATCHED) }
                    .onLeft { fail(it.toStr()) }

                assertEventStoredCorrectly(eventStore, ViewToBePatchedEvent(id, null, null, entities, Game.LOL, null))
            }
        }

        @Test
        fun `editing a wow forever view with a character without surname does not store an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.edit(
                    owner, id,
                    ViewRequest(
                        name,
                        published,
                        listOf(WowForeverEntityRequest(name = "sanxei", region = "eu")),
                        Game.WOW_FOREVER,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(MissingSurname, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `patching a wow forever view with a character without surname fails without storing an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(listOf(), listOf()),
                    emptyEntitiesState,
                    listOf(),
                    defaultCredentialsState
                )

                viewsService.patch(
                    owner,
                    id,
                    ViewPatchRequest(
                        null,
                        null,
                        listOf(WowForeverEntityRequest(name = "sanxei", region = "eu")),
                        Game.WOW_FOREVER,
                        false
                    )
                ).onRight {
                    fail()
                }.onLeft {
                    assertEquals(MissingSurname, it)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `patching a wow view with a lol entity fails without storing an event`() {
            runBlocking {
                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleWowView),
                        basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )

                viewsService.patch(
                    owner,
                    id,
                    ViewPatchRequest(null, null, listOf(LolEntityRequest("sanxei", "EUW")), Game.WOW, false)
                ).onRight {
                    fail()
                }.onLeft {
                    assertTrue(it is EntitiesDoNotMatchGame)
                }

                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `patching a view patching more than one character stores an event`() {
            runBlocking {

                val request1 = WowEntityRequest("a", "eu", "r")
                val request2 = WowEntityRequest("b", "eu", "r")
                val request3 = WowEntityRequest("c", "eu", "r")
                val request4 = WowEntityRequest("d", "eu", "r")

                val (eventStore, viewsService) = createService(
                    ViewsState(
                        listOf(basicSimpleLolView.copy(entitiesIds = listOf(1))),
                        basicSimpleLolView.entitiesIds.map { ViewEntity(it, basicSimpleLolView.id, "alias") }),
                    emptyEntitiesState,
                    listOf(),
                    CredentialsRepositoryState(listOf(Credentials(owner, password)), mapOf(owner to listOf(Role.USER)))
                )

                val characterRequests = listOf(request1, request2, request3, request4)
                viewsService.patch(
                    owner,
                    id,
                    ViewPatchRequest(null, null, characterRequests, Game.WOW, false)
                ).onRight {
                    assertOperation(it, EventType.VIEW_TO_BE_PATCHED)
                }.onLeft {
                    fail(it.toStr())
                }

                val events = eventStore.getEvents(null).toList()
                assertEquals(1, events.size)
                val actual = events.first().event
                assertTrue(actual.operationId.isNotEmpty())
                assertEquals("/views/$id", actual.aggregateRoot)
                assertEquals(owner, actual.owner)
                assertEquals(ViewToBePatchedEvent(id, null, null, characterRequests, Game.WOW, false), actual.eventData)

            }
        }
    }

    @Nested
    inner class BehaviorOfGetData {
        @Test
        fun `lol view data returns newest cached data`() {
            runBlocking {

                val simpleView = basicSimpleLolView.copy(entitiesIds = listOf(1))
                val view = View(
                    simpleView.id, simpleView.name, simpleView.owners, simpleView.published, listOf(
                        EntityWithAlias(basicLolEntity, null)
                    ), simpleView.game, simpleView.featured
                )

                val moreRecentDataCache =
                    anotherLolDataCache.copy(entityId = 1, inserted = OffsetDateTime.now().plusHours(2))

                val (_, viewsService) = createService(
                    ViewsState(
                        listOf(simpleView),
                        simpleView.entitiesIds.map { ViewEntity(it, simpleView.id, "alias") }),
                    EntitiesState(listOf(), listOf(), listOf(basicLolEntity)),
                    listOf(
                        lolDataCache.copy(entityId = 1),
                        moreRecentDataCache
                    ),
                    emptyCredentialsInitialState
                )

                assertEquals(listOf(anotherRiotData.withAlias<Data>(null)), viewsService.getData(view))
            }
        }

        @Test
        fun `view data carries the alias of each entity in the view`() {
            runBlocking {
                val simpleView = basicSimpleLolView.copy(entitiesIds = listOf(1, 2))
                val view = View(
                    simpleView.id, simpleView.name, simpleView.owners, simpleView.published, listOf(
                        EntityWithAlias(basicLolEntity, "kako"),
                        EntityWithAlias(basicLolEntity2, null)
                    ), simpleView.game, simpleView.featured
                )

                val (_, viewsService) = createService(
                    ViewsState(listOf(simpleView), listOf()),
                    EntitiesState(listOf(), listOf(), listOf(basicLolEntity, basicLolEntity2)),
                    listOf(lolDataCache.copy(entityId = 1), anotherLolDataCache.copy(entityId = 2)),
                    emptyCredentialsInitialState
                )

                assertEquals(
                    listOf(riotData.withAlias<Data>("kako"), anotherRiotData.withAlias<Data>(null)),
                    viewsService.getData(view)
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfGetCachedData {
        @Test
        fun `cached data carries the alias of each entity in the view in the view order`() {
            runBlocking {
                val simpleView = basicSimpleLolView.copy(entitiesIds = listOf(2, 1))

                val (_, viewsService) = createService(
                    ViewsState(
                        listOf(simpleView),
                        listOf(
                            ViewEntity(1, simpleView.id, "kako"),
                            ViewEntity(2, simpleView.id, null),
                            ViewEntity(1, "another-view", "other alias")
                        )
                    ),
                    EntitiesState(listOf(), listOf(), listOf(basicLolEntity, basicLolEntity2)),
                    listOf(lolDataCache.copy(entityId = 1), anotherLolDataCache.copy(entityId = 2)),
                    emptyCredentialsInitialState
                )

                assertEquals(
                    listOf(anotherRiotData.withAlias<Data>(null), riotData.withAlias<Data>("kako")),
                    viewsService.getCachedData(simpleView)
                )
            }
        }
    }

    @Nested
    inner class BehaviorOfInvitations {
        private val guest = "sanxei"
        private val otherGuest = "eric"
        private val guildView = basicSimpleWowView.copy(extraArguments = WowExtraArguments(isGuild = true))

        private suspend fun serviceWith(
            vararg views: SimpleView,
            decorateViews: (ViewsRepository) -> ViewsRepository = { it }
        ): Pair<EventStore, ViewsService> =
            createService(
                ViewsState(views.toList(), listOf()),
                emptyEntitiesState,
                listOf(),
                CredentialsRepositoryState(
                    listOf(Credentials(guest, password), Credentials(otherGuest, password)),
                    mapOf(guest to listOf(Role.USER), otherGuest to listOf(Role.USER))
                ),
                decorateViews = decorateViews
            )

        private suspend fun ViewsService.tokenFor(viewId: String): String =
            invite(owner, viewId).getOrNull()!!.token

        @Test
        fun `an invited user joins the view as one more owner`() {
            runBlocking {
                val (eventStore, service) = serviceWith(basicSimpleWowView)

                val operation = service.acceptInvitation(guest, id, service.tokenFor(id)).getOrNull()!!

                assertEquals(id, operation.resourceId)
                assertOperation(operation, EventType.VIEW_OWNER_TO_BE_JOINED)
                val event = eventStore.getEvents(null).toList().single().event
                assertEquals("/views/$id", event.aggregateRoot)
                assertEquals(guest, event.owner)
                assertEquals(ViewOwnerToBeJoinedEvent(id, guest, invitedBy = owner), event.eventData)
            }
        }

        @Test
        fun `an invitation expires after an hour`() {
            runBlocking {
                val (_, service) = serviceWith(basicSimpleWowView)

                val before = OffsetDateTime.now()
                val expiresAt = service.invite(owner, id).getOrNull()!!.expiresAt
                val after = OffsetDateTime.now()

                assertTrue(expiresAt in before.plusHours(1)..after.plusHours(1))
            }
        }

        @Test
        fun `every invitation has its own token and only its hash is stored`() {
            runBlocking {
                val stored = mutableListOf<ViewInvitation>()
                val (_, service) = serviceWith(basicSimpleWowView) { views ->
                    object : ViewsRepository by views {
                        override suspend fun addInvitationIfOwner(invitation: ViewInvitation, now: OffsetDateTime): Boolean {
                            stored.add(invitation)
                            return views.addInvitationIfOwner(invitation, now)
                        }
                    }
                }

                val tokens = listOf(service.tokenFor(id), service.tokenFor(id))

                assertEquals(2, tokens.toSet().size)
                assertTrue(tokens.all { it.matches(Regex("[A-Za-z0-9_-]{43}")) })
                assertEquals(2, stored.map { it.tokenHash }.toSet().size)
                assertTrue(stored.none { it.tokenHash in tokens })
            }
        }

        @Test
        fun `only the owners of a view can invite`() {
            runBlocking {
                val (_, service) = serviceWith(basicSimpleWowView)

                assertEquals(Either.Left(NotEnoughPermissions(guest)), service.invite(guest, id))
                assertEquals(Either.Left(NotFound("other")), service.invite(owner, "other"))
            }
        }

        @Test
        fun `an owner who leaves while inviting can't invite`() {
            runBlocking {
                val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "eric"))
                val (_, service) = serviceWith(sharedView) { views ->
                    object : ViewsRepository by views {
                        override suspend fun addInvitationIfOwner(invitation: ViewInvitation, now: OffsetDateTime): Boolean {
                            views.removeOwner(id, owner)
                            return views.addInvitationIfOwner(invitation, now)
                        }
                    }
                }

                assertEquals(Either.Left(NotEnoughPermissions(owner)), service.invite(owner, id))
            }
        }

        @Test
        fun `nobody is invited to a guild view`() {
            runBlocking {
                val (_, service) = serviceWith(guildView)

                assertEquals(Either.Left(GuildViewNotInvitable), service.invite(owner, id))
            }
        }

        @Test
        fun `nobody is invited to an unpublished view`() {
            runBlocking {
                val (_, service) = serviceWith(basicSimpleWowView.copy(published = false))

                assertEquals("VIEW_NOT_PUBLISHED", service.invite(owner, id).leftOrNull()?.toProblem()?.code)
            }
        }

        @Test
        fun `an invitation that is unknown, used or of another view is not valid`() {
            runBlocking {
                val (eventStore, service) = serviceWith(basicSimpleWowView, basicSimpleLolView.copy(id = "other"))
                val token = service.tokenFor(id)

                assertEquals(Either.Left(InvitationNotValid), service.acceptInvitation(guest, id, "unknown"))
                assertEquals(Either.Left(InvitationNotValid), service.acceptInvitation(guest, "other", token))
                assertNoEventsStored(eventStore)

                assertTrue(service.acceptInvitation(guest, id, token).isRight())
                assertEquals(Either.Left(InvitationNotValid), service.acceptInvitation(guest, id, token))
            }
        }

        @Test
        fun `an invitation used by someone else meanwhile is not valid`() {
            runBlocking {
                val (eventStore, service) = serviceWith(basicSimpleWowView) { views ->
                    object : ViewsRepository by views {
                        override suspend fun useInvitation(
                            viewId: String,
                            tokenHash: String,
                            now: OffsetDateTime
                        ): ViewInvitation? {
                            views.useInvitation(viewId, tokenHash, now)
                            return views.useInvitation(viewId, tokenHash, now)
                        }
                    }
                }

                val result = service.acceptInvitation(guest, id, service.tokenFor(id))

                assertEquals(Either.Left(InvitationNotValid), result)
                assertNoEventsStored(eventStore)
            }
        }

        @Test
        fun `an owner opening an invitation does not use it`() {
            runBlocking {
                val (_, service) = serviceWith(basicSimpleWowView)
                val token = service.tokenFor(id)

                assertEquals(Either.Left(AlreadyViewOwner(id)), service.acceptInvitation(owner, id, token))

                assertTrue(service.acceptInvitation(guest, id, token).isRight())
            }
        }

        @Test
        fun `someone at the maximum number of views does not use the invitation`() {
            runBlocking {
                val guestViews = listOf("guest-1", "guest-2").map {
                    basicSimpleWowView.copy(id = it, owners = listOf(guest))
                }
                val (eventStore, service) = serviceWith(basicSimpleWowView, *guestViews.toTypedArray())
                val token = service.tokenFor(id)

                assertEquals(Either.Left(TooMuchViews), service.acceptInvitation(guest, id, token))
                assertNoEventsStored(eventStore)

                assertTrue(service.acceptInvitation(otherGuest, id, token).isRight())
            }
        }
    }

    @Nested
    inner class BehaviorOfFollowView {
        private val follower = "sanxei"
        private val allViews = GetViewsQuery(null, false, null, null, false)

        private suspend fun serviceWith(
            vararg views: SimpleView,
            role: Role = Role.USER,
            decorateViews: (ViewsRepository) -> ViewsRepository = { it }
        ): ViewsService =
            createService(
                ViewsState(views.toList(), listOf()),
                emptyEntitiesState,
                listOf(),
                CredentialsRepositoryState(
                    listOf(Credentials(follower, password)),
                    mapOf(follower to listOf(role))
                ),
                decorateViews = decorateViews
            ).second

        private suspend fun ViewsService.followedViews() = getFollowedViews(follower, allViews).second

        private fun lolViews(amount: Int) =
            (1..amount).map { basicSimpleLolView.copy(id = "lol-$it") }.toTypedArray()

        @Test
        fun `following a view adds it to the followed views`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView)

                assertEquals(Either.Right(Unit), service.follow(follower, id))

                assertEquals(listOf(basicSimpleWowView), service.followedViews())
            }
        }

        @Test
        fun `a view that does not exist can't be followed`() {
            runBlocking {
                assertEquals(Either.Left(NotFound(id)), serviceWith().follow(follower, id))
            }
        }

        @Test
        fun `a view deleted while it is being followed is not found`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView) { views ->
                    object : ViewsRepository by views {
                        override suspend fun addFollower(viewId: String, follower: String): Boolean {
                            views.delete(viewId)
                            return views.addFollower(viewId, follower)
                        }
                    }
                }

                assertEquals(Either.Left(NotFound(id)), service.follow(follower, id))
            }
        }

        @Test
        fun `a guild view can't be followed`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView.copy(extraArguments = WowExtraArguments(isGuild = true)))

                assertEquals(Either.Left(GuildViewNotFollowable), service.follow(follower, id))
                assertEquals(listOf(), service.followedViews())
            }
        }

        @Test
        fun `an unpublished view can't be followed`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView.copy(published = false))

                assertEquals("VIEW_NOT_PUBLISHED", service.follow(follower, id).leftOrNull()?.toProblem()?.code)
            }
        }

        @Test
        fun `an owner can't follow their own view`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView.copy(owners = listOf(follower)))

                assertEquals(Either.Left(AlreadyViewOwner(id)), service.follow(follower, id))
                assertEquals(listOf(), service.followedViews())
            }
        }

        @Test
        fun `a user can follow 10 views of a game and no more`() {
            runBlocking {
                val service = serviceWith(*lolViews(11))

                (1..10).forEach { assertEquals(Either.Right(Unit), service.follow(follower, "lol-$it")) }

                assertEquals(Either.Left(TooMuchFollowedViews), service.follow(follower, "lol-11"))
                assertEquals(10, service.followedViews().size)
            }
        }

        @Test
        fun `following again a view works at the maximum number of followed views`() {
            runBlocking {
                val service = serviceWith(*lolViews(10))
                (1..10).forEach { service.follow(follower, "lol-$it") }

                assertEquals(Either.Right(Unit), service.follow(follower, "lol-1"))
                assertEquals(10, service.followedViews().size)
            }
        }

        @Test
        fun `reaching the maximum number of followed views of a game still allows following another game's`() {
            runBlocking {
                val service = serviceWith(*lolViews(10), basicSimpleWowView)
                (1..10).forEach { service.follow(follower, "lol-$it") }

                assertEquals(Either.Right(Unit), service.follow(follower, id))
            }
        }

        @Test
        fun `followed views do not count towards the maximum number of own views`() {
            runBlocking {
                val service = serviceWith(*lolViews(2))
                (1..2).forEach { service.follow(follower, "lol-$it") }

                val result = service.create(follower, ViewRequest(name, published, listOf(), Game.LOL, false))

                assertTrue(result.isRight())
            }
        }

        @Test
        fun `admins have no maximum number of followed views`() {
            runBlocking {
                val service = serviceWith(*lolViews(11), role = Role.ADMIN)

                (1..11).forEach { assertEquals(Either.Right(Unit), service.follow(follower, "lol-$it")) }
            }
        }

        @Test
        fun `service accounts can't follow views`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView, role = Role.SERVICE)

                assertEquals(Either.Left(TooMuchFollowedViews), service.follow(follower, id))
            }
        }

        @Test
        fun `unfollowing a view removes it from the followed views`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView)
                service.follow(follower, id)

                assertEquals(Either.Right(Unit), service.unfollow(follower, id))

                assertEquals(listOf(), service.followedViews())
            }
        }

        @Test
        fun `an unpublished view can be unfollowed`() {
            runBlocking {
                val unpublishing = ViewsInMemoryRepository()
                val service = serviceWith { unpublishing }
                unpublishing.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
                service.follow(follower, id)
                unpublishing.patch(id, null, false, null, null)

                assertEquals(Either.Right(Unit), service.unfollow(follower, id))
            }
        }

        @Test
        fun `unfollowing a view that is not followed or does not exist fails`() {
            runBlocking {
                val service = serviceWith(basicSimpleWowView)

                assertEquals(Either.Left(ViewNotFollowed(id)), service.unfollow(follower, id))
                assertEquals(Either.Left(ViewNotFollowed("unknown")), service.unfollow(follower, "unknown"))
            }
        }
    }

    private suspend fun createService(
        viewsState: ViewsState,
        entitiesState: EntitiesState,
        dataCacheState: List<DataCache>,
        credentialState: CredentialsRepositoryState,
        groupsState: GroupsState = GroupsState(listOf()),
        decorateViews: (ViewsRepository) -> ViewsRepository = { it },
    ): Pair<EventStore, ViewsService> {
        val viewsRepository = decorateViews(ViewsInMemoryRepository().withState(viewsState))
        val entitiesRepository = EntitiesInMemoryRepository()
            .withState(entitiesState)
        val dataCacheRepository = DataCacheInMemoryRepository()
            .withState(dataCacheState)
        val credentialsRepository = CredentialsInMemoryRepository()
            .withState(credentialState)
        val eventStore = EventStoreInMemory()

        val credentialsService = CredentialsService(credentialsRepository)

        val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
        val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
        val lolResolver = LolEntityResolver(entitiesRepository, riotClient)

        val entitiesResolver = EntityResolverProvider(
            wowResolver = wowResolver,
            wowClassicResolver = wowClassicResolver,
            lolResolver = lolResolver,
            wowForeverResolver = mock()
        )

        val entitiesService = EntitiesService(entitiesRepository, entitiesResolver, mock(), mock())

        val dataCacheService =
            DataCacheService(dataCacheRepository)
        val service =
            ViewsService(
                viewsRepository,
                entitiesService,
                GroupsService(WowGuildsInMemoryRepository().withState(groupsState), mapOf()),
                dataCacheService,
                credentialsService,
                eventStore
            )

        return Pair(eventStore, service)
    }

    private fun assertOperation(operation: Operation, expectedType: EventType) {
        assertTrue(operation.id.isNotEmpty())
        assertEquals(expectedType, operation.type)
    }

    private suspend fun assertEventStoredCorrectly(
        eventStore: EventStore,
        viewName: String,
        published: Boolean,
        characters: List<EntityRequest>,
        game: Game,
        featured: Boolean,
    ) {
        val events = eventStore.getEvents(null).toList()
        assertEquals(1, events.size)
        val actual = events.first().event
        val data = actual.eventData as ViewToBeCreatedEvent

        assertTrue(actual.operationId.isNotEmpty())
        assertEquals("/views/${data.id}", actual.aggregateRoot)
        assertEquals(owner, actual.owner)
        assertTrue(data.id != actual.operationId)
        assertEquals(viewName, data.name)
        assertEquals(published, data.published)
        assertEquals(characters, data.entities)
        assertEquals(game, data.game)
        assertEquals(owner, data.owner)
        assertEquals(featured, data.featured)
    }

    private suspend fun assertEventStoredCorrectly(eventStore: EventStore, eventData: EventData) {
        val events = eventStore.getEvents(null).toList()
        assertEquals(1, events.size)
        val actual = events.first().event
        val viewId = when (eventData) {
            is ViewToBeEditedEvent -> eventData.id
            is ViewToBePatchedEvent -> eventData.id
            is ViewToBeDeletedEvent -> eventData.id
            is ViewOwnerToBeJoinedEvent -> eventData.id
            is ViewOwnerToBeLeftEvent -> eventData.id
            else -> fail("$eventData is not a view command")
        }
        assertTrue(actual.operationId.isNotEmpty())
        assertEquals("/views/$viewId", actual.aggregateRoot)
        assertEquals(owner, actual.owner)
        assertEquals(eventData, actual.eventData)
    }

    private suspend fun assertNoEventsStored(eventStore: EventStore) {
        val events = eventStore.getEvents(null).toList()
        assertEquals(0, events.size)
    }
}
