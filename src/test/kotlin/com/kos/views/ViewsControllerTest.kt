package com.kos.views

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.assertTrue
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.raiderio.RaiderIoClient
import com.kos.clients.riot.RiotClient
import com.kos.common.error.*
import com.kos.common.getLeftOrNull
import com.kos.credentials.CredentialsService
import com.kos.credentials.CredentialsTestHelper.basicCredentials
import com.kos.credentials.CredentialsTestHelper.emptyCredentialsState
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.datacache.BlizzardMockHelper
import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.RaiderIoMockHelper
import com.kos.datacache.RaiderIoMockHelper.raiderIoData
import com.kos.datacache.RaiderIoMockHelper.raiderIoDataString
import com.kos.datacache.RaiderIoMockHelper.raiderioCachedData
import com.kos.datacache.RiotMockHelper.riotData
import com.kos.datacache.TestHelper.lolDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowRequest2
import com.kos.entities.EntitiesTestHelper.emptyEntitiesState
import com.kos.entities.EntitiesTestHelper.lolEntityRequest
import com.kos.entities.EntityResolverProvider
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.withAlias
import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.WowGuild
import com.kos.entities.groups.repository.GroupsState
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.roles.Role
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.views.ViewsTestHelper.basicSimpleGameViews
import com.kos.views.ViewsTestHelper.basicSimpleLolView
import com.kos.views.ViewsTestHelper.basicSimpleWowClassicView
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.ViewsTestHelper.owner
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import io.ktor.http.*
import io.mockk.InternalPlatformDsl.toStr
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.OffsetDateTime
import kotlin.test.*

//TODO: Behaviour of get cached data

class ViewsControllerTest {
    private val raiderIoClient = mock(RaiderIoClient::class.java)
    private val riotClient = mock(RiotClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val viewsRepository = ViewsInMemoryRepository()
    private val entitiesRepository = EntitiesInMemoryRepository()
    private val dataCacheRepository = DataCacheInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val rolesActivitiesRepository = RolesActivitiesInMemoryRepository()
    private val eventStore = EventStoreInMemory()
    private val groupsRepository = WowGuildsInMemoryRepository()

    private suspend fun createController(
        credentialsState: CredentialsRepositoryState,
        viewsState: ViewsState,
        entitiesState: EntitiesState,
        dataCacheState: List<DataCache>,
        groupsState: GroupsState = GroupsState(listOf()),
    ): ViewsController {
        val viewsRepositoryWithState = viewsRepository.withState(viewsState)
        entitiesRepository.withState(entitiesState)
        val dataCacheRepositoryWithState = dataCacheRepository.withState(dataCacheState)
        val credentialsRepositoryWithState = credentialsRepository.withState(credentialsState)

        val dataCacheService =
            DataCacheService(dataCacheRepositoryWithState)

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

        val credentialsService = CredentialsService(credentialsRepositoryWithState)
        val groupsService = GroupsService(groupsRepository.withState(groupsState), mapOf())
        val viewsService = ViewsService(
            viewsRepositoryWithState,
            entitiesService,
            groupsService,
            dataCacheService,
            credentialsService,
            eventStore
        )

        return ViewsController(viewsService, groupsService)
    }

    @BeforeTest
    fun beforeEach() {
        viewsRepository.clear()
        entitiesRepository.clear()
        dataCacheRepository.clear()
        credentialsRepository.clear()
        rolesActivitiesRepository.clear()
        groupsRepository.clear()
    }

    @Test
    fun `i can get views returns only one view since the limit is 1`() {
        runBlocking {
            val limit = 1

            val controller = createController(
                emptyCredentialsState,
                ViewsState(basicSimpleGameViews, listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                limit,
                controller.getViews(
                    "owner",
                    setOf(Activities.getAnyViews),
                    GetViewsQuery(Game.WOW, true, null, limit, false)
                )
                    .getOrNull()?.second?.size
            )
        }
    }

    @Test
    fun `i can get views returns empty since given page and limit`() {
        runBlocking {
            val limit = 10
            val page = 2

            val controller = createController(
                emptyCredentialsState,
                ViewsState(basicSimpleGameViews, listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                0,
                controller.getViews(
                    "owner",
                    setOf(Activities.getAnyViews),
                    GetViewsQuery(Game.WOW, true, page, limit, false)
                )
                    .getOrNull()?.second?.size
            )
        }
    }

    @Test
    fun `i can get views returns only wow featured views`() {
        runBlocking {
            val featuredView = basicSimpleWowView.copy(featured = true)

            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(basicSimpleWowView, featuredView), listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                listOf(featuredView),
                controller.getViews(
                    "owner",
                    setOf(Activities.getAnyViews),
                    GetViewsQuery(Game.WOW, true, null, null, false)
                ).getOrNull()?.second
            )
        }
    }

    @Test
    fun `i can get views returns featured views with metadata`() {
        runBlocking {
            val views = listOf(basicSimpleWowView, basicSimpleWowView.copy(featured = true))

            val controller = createController(
                emptyCredentialsState,
                ViewsState(views, listOf()),
                emptyEntitiesState,
                listOf()
            )

            val featuredViews =
                controller.getViews(
                    "owner",
                    setOf(Activities.getAnyViews),
                    GetViewsQuery(Game.WOW, true, null, null, true)
                ).getOrNull()

            assertEquals(
                views.count { it.game == Game.WOW && it.featured },
                featuredViews?.first?.totalCount
            )
        }
    }

    @Test
    fun `i can get views returns only owner views`() {
        runBlocking {
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(basicSimpleWowView, basicSimpleWowView.copy(owners = listOf("not-owner"))), listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                listOf(basicSimpleWowView),
                controller.getViews(
                    "owner",
                    setOf(Activities.getOwnViews),
                    GetViewsQuery(null, false, null, null, false)
                ).getOrNull()?.second
            )
        }
    }

    @Test
    fun `i can get own views paginated and with metadata`() {
        runBlocking {
            val myViews = (1..3).map { basicSimpleWowView.copy(id = "own-$it") }
            val controller = createController(
                emptyCredentialsState,
                ViewsState(myViews, listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.getViews(
                "owner",
                setOf(Activities.getOwnViews),
                GetViewsQuery(null, false, 1, 2, true)
            ).getOrNull()

            assertEquals(myViews.take(2), result?.second)
            assertEquals(3, result?.first?.totalCount)
        }
    }

    @Test
    fun `i can get views returns all views if perms are given`() {
        runBlocking {
            val notOwnerView = basicSimpleWowView.copy(owners = listOf("not-owner"))
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(basicSimpleWowView, notOwnerView), listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                listOf(basicSimpleWowView, notOwnerView),
                controller.getViews(
                    "owner",
                    setOf(Activities.getAnyViews),
                    GetViewsQuery(null, false, null, null, false)
                ).getOrNull()?.second
            )
        }
    }

    @Test
    fun `i can get view returns view only if i own it`() {
        runBlocking {
            val notOwnerView = basicSimpleWowView.copy(owners = listOf("not-owner"), id = "2")
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(basicSimpleWowView, notOwnerView), listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                basicSimpleWowView,
                controller.getView("owner", basicSimpleWowView.id, setOf(Activities.getOwnView)).getOrNull()?.toSimple()
            )
            assertEquals(
                NotEnoughPermissions("owner"),
                controller.getView("owner", notOwnerView.id, setOf(Activities.getOwnView)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `i can't get view that does not exist`() {
        runBlocking {
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(), listOf()),
                emptyEntitiesState,
                listOf()
            )
            assertEquals(
                NotFound(basicSimpleWowView.id),
                controller.getView("owner", basicSimpleWowView.id, setOf(Activities.getOwnView)).getLeftOrNull()
            )
        }
    }

    @Test
    fun `without permissions i am not told whether a view exists or is published`() {
        runBlocking {
            val unpublishedView = basicSimpleWowView.copy(published = false)
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(unpublishedView), listOf()),
                emptyEntitiesState,
                listOf()
            )
            val missing = "does-not-exist"
            val expected = NotEnoughPermissions("sanxei")

            assertEquals(expected, controller.getView("sanxei", missing, setOf()).getLeftOrNull())
            assertEquals(expected, controller.getViewData("sanxei", missing, setOf()).getLeftOrNull())
            assertEquals(expected, controller.getViewData("sanxei", unpublishedView.id, setOf()).getLeftOrNull())
            assertEquals(expected, controller.getViewCachedData("sanxei", missing, setOf()).getLeftOrNull())
            assertEquals(expected, controller.getViewCachedData("sanxei", unpublishedView.id, setOf()).getLeftOrNull())
            assertEquals(expected, controller.deleteView("sanxei", missing, setOf()).getLeftOrNull())
        }
    }

    @Test
    fun `i can create views`() {
        runBlocking {
            val user = "owner"

            val controller = createController(
                CredentialsRepositoryState(
                    listOf(basicCredentials.copy(userName = user)),
                    mapOf(owner to listOf(Role.USER))
                ),
                ViewsState(listOf(), listOf()),
                emptyEntitiesState,
                listOf()
            )

            controller.createView(
                user,
                ViewRequest(basicSimpleWowView.name, true, listOf(), Game.WOW, false),
                setOf(Activities.createViews)
            ).onRight {
                assertTrue(it.id.isNotEmpty())
                assertEquals(EventType.VIEW_TO_BE_CREATED, it.type)
            }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can't create views`() {
        runBlocking {
            val user = "owner"

            val controller = createController(
                CredentialsRepositoryState(
                    listOf(basicCredentials.copy(userName = user)),
                    mapOf(owner to listOf(Role.USER))
                ),
                ViewsState(listOf(), listOf()),
                emptyEntitiesState,
                listOf()
            )
            controller.createView(
                user,
                ViewRequest(basicSimpleWowView.name, true, listOf(), Game.WOW, true),
                setOf(Activities.createViews)
            )
                .onRight {
                    fail("function behaved correctly when we were expecting failure")
                }
                .onLeft {
                    assertTrue(it is CantFeatureView)
                }
        }
    }

    @Test
    fun `i can't create too much views`() {
        runBlocking {
            val controller = createController(
                CredentialsRepositoryState(
                    listOf(basicCredentials.copy(userName = "owner")),
                    mapOf(owner to listOf(Role.USER))
                ),
                ViewsState(listOf(basicSimpleWowView, basicSimpleWowView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            assertIs<TooMuchViews>(
                controller.createView(
                    "owner",
                    ViewRequest(basicSimpleWowView.name, true, listOf(), Game.WOW, false),
                    setOf(Activities.createViews)
                ).getLeftOrNull()
            )
        }
    }

    @Test
    fun `i can get wow view data`() {
        runBlocking {
            val viewWithEntities = basicSimpleWowView.copy(entitiesIds = listOf(1))
            val controller = createController(
                emptyCredentialsState,
                ViewsState(
                    listOf(viewWithEntities),
                    viewWithEntities.entitiesIds.map { ViewEntity(it, viewWithEntities.id, "alias") }),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(DataCache(basicWowEntity.id, raiderIoDataString, OffsetDateTime.now(), Game.WOW))
            )

            `when`(raiderIoClient.get(basicWowEntity)).thenReturn(RaiderIoMockHelper.get(basicWowEntity))

            controller.getViewData("owner", basicSimpleWowView.id, setOf(Activities.getViewData))
                .onRight {
                    assertEquals(
                        ViewData(
                            basicSimpleWowView.name,
                            basicSimpleWowView.game,
                            null,
                            raiderIoData.map { data -> data.withAlias("alias") }), it
                    )
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can get lol view data`() {
        runBlocking {
            val viewWithEntities = basicSimpleLolView.copy(entitiesIds = listOf(2))
            val controller = createController(
                emptyCredentialsState,
                ViewsState(
                    listOf(viewWithEntities),
                    viewWithEntities.entitiesIds.map { ViewEntity(it, viewWithEntities.id, "alias") }),
                EntitiesState(listOf(), listOf(), listOf(basicLolEntity.copy(id = 2))),
                listOf(lolDataCache)
            )

            controller.getViewData("owner", basicSimpleLolView.id, setOf(Activities.getViewData))
                .onRight {
                    assertEquals(ViewData(basicSimpleLolView.name, basicSimpleLolView.game, null, listOf(riotData.withAlias("alias"))), it)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can get wow cached data`() {
        runBlocking {

            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(basicSimpleWowView.copy(entitiesIds = listOf(1))), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(wowDataCache)
            )

            controller.getViewCachedData("owner", basicSimpleWowView.id, setOf(Activities.getViewCachedData))
                .onRight {
                    assertEquals(ViewData(basicSimpleWowView.name, basicSimpleWowView.game, null, listOf(raiderioCachedData.withAlias(null))), it)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `the data and the cached data of a guild view say which guild it is of`() {
        runBlocking {
            val guild = WowGuild("method", "twisting-nether", "eu", 999)
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(guildView), listOf()),
                EntitiesState(listOf(), listOf(), listOf()),
                listOf(),
                GroupsState(listOf(Triple(guild, guildView.id, Game.WOW)))
            )
            val expected = Either.Right(ViewData(guildView.name, guildView.game, guild, listOf(), guildView.extraArguments))

            assertEquals(expected, controller.getViewData("someone", guildView.id, setOf(Activities.getViewData)))
            assertEquals(
                expected,
                controller.getViewCachedData("someone", guildView.id, setOf(Activities.getViewCachedData))
            )
        }
    }

    @Test
    fun `the data and the cached data of a wow classic view say which mode it is of`() {
        runBlocking {
            val hardcoreView = basicSimpleWowClassicView.copy(
                extraArguments = WowClassicExtraArguments(WowClassicMode.ERA_HARDCORE)
            )
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(hardcoreView), listOf()),
                EntitiesState(listOf(), listOf(), listOf()),
                listOf()
            )
            val expected = Either.Right(
                ViewData(hardcoreView.name, hardcoreView.game, null, listOf(), WowClassicExtraArguments(WowClassicMode.ERA_HARDCORE))
            )

            assertEquals(expected, controller.getViewData("someone", hardcoreView.id, setOf(Activities.getViewData)))
            assertEquals(
                expected,
                controller.getViewCachedData("someone", hardcoreView.id, setOf(Activities.getViewCachedData))
            )
        }
    }

    @Test
    fun `i can get lol cached data`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner")),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleLolView.copy(entitiesIds = listOf(2))), listOf()),
                EntitiesState(listOf(), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            controller.getViewCachedData("owner", basicSimpleLolView.id, setOf(Activities.getViewCachedData))
                .onRight {
                    assertEquals(ViewData(basicSimpleLolView.name, basicSimpleLolView.game, null, listOf(riotData.withAlias(null))), it)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can get cached data with the alias of each entity in the view`() {
        runBlocking {
            val viewWithEntities = basicSimpleLolView.copy(entitiesIds = listOf(2))
            val controller = createController(
                emptyCredentialsState,
                ViewsState(listOf(viewWithEntities), listOf(ViewEntity(2, viewWithEntities.id, "kako"))),
                EntitiesState(listOf(), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            controller.getViewCachedData("owner", basicSimpleLolView.id, setOf(Activities.getViewCachedData))
                .onRight {
                    assertEquals(ViewData(basicSimpleLolView.name, basicSimpleLolView.game, null, listOf(riotData.withAlias("kako"))), it)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can edit wow data`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner")),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            `when`(
                blizzardClient.getRetailProfile(basicWowRequest2.region, basicWowRequest2.realm, basicWowRequest2.name)
            ).thenReturn(BlizzardMockHelper.getCharacterProfile(basicWowRequest2))

            val viewRequest = ViewRequest("new-name", false, entities = listOf(basicWowRequest2), Game.WOW, false)

            controller.editView("owner", viewRequest, basicSimpleWowView.id, setOf(Activities.editAnyView))
                .onRight {
                    assertTrue(it.id.isNotEmpty())
                    assertEquals(EventType.VIEW_TO_BE_EDITED, it.type)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can't edit wow data`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner")),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            `when`(
                blizzardClient.getRetailProfile(basicWowRequest2.region, basicWowRequest2.realm, basicWowRequest2.name)
            ).thenReturn(BlizzardMockHelper.getCharacterProfile(basicWowRequest2))

            val viewRequest = ViewRequest("new-name", false, entities = listOf(basicWowRequest2), Game.WOW, true)

            controller.editView("owner", viewRequest, basicSimpleWowView.id, setOf(Activities.editAnyView))
                .onRight {
                    fail("function behaved correctly when we were expecting failure")
                }
                .onLeft {
                    assertTrue(it is CantFeatureView)
                }
        }
    }

    @Test
    fun `i can patch a view`() {
        runBlocking {
            val user = "owner"

            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = user)),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            val viewPatchRequest =
                ViewPatchRequest("new-name", false, entities = listOf(lolEntityRequest), Game.LOL, null)

            controller.patchView(user, viewPatchRequest, basicSimpleLolView.id, setOf(Activities.editOwnView))
                .onRight {
                    assertTrue(it.id.isNotEmpty())
                    assertEquals(EventType.VIEW_TO_BE_PATCHED, it.type)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can't patch a view because user can't feature a view`() {
        runBlocking {
            val user = "owner"

            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = user)),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            val viewPatchRequest =
                ViewPatchRequest("new-name", false, entities = listOf(lolEntityRequest), Game.LOL, true)

            controller.patchView(user, viewPatchRequest, basicSimpleLolView.id, setOf(Activities.editOwnView))
                .onRight {
                    fail("function behaved correctly when we were expecting failure")
                }
                .onLeft {
                    assertTrue(it is CantFeatureView)
                }
        }
    }

    private val guildView = basicSimpleWowView.copy(extraArguments = WowExtraArguments(isGuild = true))
    private val ownerWithUserRole = CredentialsRepositoryState(
        listOf(basicCredentials.copy(userName = "owner")),
        mapOf(Pair("owner", listOf(Role.USER)))
    )

    @Test
    fun `creating a guild view of a tracked guild joins the tracking view`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(
                    listOf(guildView.copy(id = "another-users-view", owners = listOf("another-user"))),
                    listOf()
                ),
                emptyEntitiesState,
                listOf(),
                GroupsState(
                    listOf(
                        Triple(
                            WowGuild("method", "twisting-nether", "eu", 999),
                            "another-users-view",
                            Game.WOW
                        )
                    )
                )
            )

            val result = controller.createView(
                "owner",
                ViewRequest(
                    "method",
                    true,
                    listOf(WowEntityRequest("method", "eu", "twisting-nether")),
                    Game.WOW,
                    false,
                    WowExtraArguments(isGuild = true)
                ),
                setOf(Activities.createViews)
            )

            assertEquals("another-users-view", result.getOrNull()?.resourceId)
            assertEquals(EventType.VIEW_OWNER_TO_BE_JOINED, result.getOrNull()?.type)
        }
    }

    @Test
    fun `creating a guild view whose view the user already owns responds with that view in the problem detail`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView.copy(id = "owned-view", owners = listOf("owner"))), listOf()),
                emptyEntitiesState,
                listOf(),
                GroupsState(listOf(Triple(WowGuild("method", "twisting-nether", "eu", 999), "owned-view", Game.WOW)))
            )

            val result = controller.createView(
                "owner",
                ViewRequest(
                    "method",
                    true,
                    listOf(WowEntityRequest("method", "eu", "twisting-nether")),
                    Game.WOW,
                    false,
                    WowExtraArguments(isGuild = true)
                ),
                setOf(Activities.createViews)
            )

            assertEquals(
                Problem(
                    HttpStatusCode.Conflict,
                    "ALREADY_VIEW_OWNER",
                    "Already an owner of the view",
                    "owned-view"
                ),
                result.leftOrNull()?.toProblem()
            )
        }
    }

    private val guildViewNotEditable =
        Problem(
            HttpStatusCode.BadRequest,
            "GUILD_VIEW_NOT_EDITABLE",
            "Guild views can't be renamed or have their entities changed"
        )

    @Test
    fun `editing a guild view is rejected for its owners`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.editView(
                "owner",
                ViewRequest("new-name", true, listOf(), Game.WOW, false),
                guildView.id,
                setOf(Activities.editOwnView)
            )

            assertEquals(guildViewNotEditable, result.leftOrNull()?.toProblem())
            assertEquals(0, eventStore.getEvents(null).toList().size)
        }
    }

    @Test
    fun `editing a guild view is rejected even for someone who can edit any view`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.editView(
                "admin",
                ViewRequest(guildView.name, true, listOf(), Game.WOW, false),
                guildView.id,
                setOf(Activities.editAnyView)
            )

            assertEquals(guildViewNotEditable, result.leftOrNull()?.toProblem())
            assertEquals(0, eventStore.getEvents(null).toList().size)
        }
    }

    @Test
    fun `patching a guild view to unpublish it is rejected`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.patchView(
                "owner",
                ViewPatchRequest(published = false, game = Game.WOW),
                guildView.id,
                setOf(Activities.editOwnView)
            )

            assertEquals(Either.Left(GuildViewMustBePublished), result)
        }
    }

    @Test
    fun `patching the name of a guild view is rejected`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.patchView(
                "admin",
                ViewPatchRequest(name = "new-name", game = Game.WOW),
                guildView.id,
                setOf(Activities.editAnyView)
            )

            assertEquals(guildViewNotEditable, result.leftOrNull()?.toProblem())
            assertEquals(0, eventStore.getEvents(null).toList().size)
        }
    }

    @Test
    fun `patching the entities of a guild view is rejected`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.patchView(
                "owner",
                ViewPatchRequest(entities = listOf(WowEntityRequest("sanxei", "eu", "zuljin")), game = Game.WOW),
                guildView.id,
                setOf(Activities.editOwnView)
            )

            assertEquals(guildViewNotEditable, result.leftOrNull()?.toProblem())
            assertEquals(0, eventStore.getEvents(null).toList().size)
        }
    }

    @Test
    fun `featuring a guild view stores an event`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(guildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            controller.patchView(
                "owner",
                ViewPatchRequest(featured = true, game = Game.WOW),
                guildView.id,
                setOf(Activities.editOwnView, Activities.featureView)
            ).onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `an owner deleting a guild view leaves it`() {
        runBlocking {
            val sharedGuildView = guildView.copy(owners = listOf("owner", "sanxei"))
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(sharedGuildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.deleteView("owner", sharedGuildView.id, setOf(Activities.deleteOwnView))

            assertEquals(EventType.VIEW_OWNER_TO_BE_LEFT, result.getOrNull()?.type)
        }
    }

    @Test
    fun `someone who can delete any view deletes a guild view they don't own for every owner`() {
        runBlocking {
            val sharedGuildView = guildView.copy(owners = listOf("owner", "sanxei"))
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(sharedGuildView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            val result = controller.deleteView("admin", sharedGuildView.id, setOf(Activities.deleteAnyView))

            assertEquals(EventType.VIEW_TO_BE_DELETED, result.getOrNull()?.type)
        }
    }

    @Test
    fun `patching a character view to unpublish it stores an event`() {
        runBlocking {
            val controller = createController(
                ownerWithUserRole,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                emptyEntitiesState,
                listOf()
            )

            controller.patchView(
                "owner",
                ViewPatchRequest(published = false, game = Game.WOW),
                basicSimpleWowView.id,
                setOf(Activities.editOwnView)
            ).onLeft { fail(it.toStr()) }
        }
    }

    @Test
    fun `i can patch a view because user can feature a view`() {
        runBlocking {
            val user = "owner"

            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = user)),
                mapOf(Pair("owner", listOf(Role.ADMIN)))
            )

            val controller = createController(
                credentialsState,
                ViewsState(listOf(basicSimpleWowView), listOf()),
                EntitiesState(listOf(basicWowEntity), listOf(), listOf(basicLolEntity)),
                listOf(lolDataCache)
            )

            val viewPatchRequest =
                ViewPatchRequest("new-name", false, entities = listOf(lolEntityRequest), Game.LOL, true)

            controller.patchView(
                user,
                viewPatchRequest,
                basicSimpleLolView.id,
                setOf(Activities.editOwnView, Activities.featureView)
            )
                .onRight {
                    assertTrue(it.id.isNotEmpty())
                    assertEquals(EventType.VIEW_TO_BE_PATCHED, it.type)
                }
                .onLeft { fail(it.toStr()) }
        }
    }

    private suspend fun controllerWithFollower(vararg views: SimpleView) = createController(
        CredentialsRepositoryState(
            listOf(basicCredentials.copy(userName = "sanxei")),
            mapOf("sanxei" to listOf(Role.USER))
        ),
        ViewsState(views.toList(), listOf()),
        emptyEntitiesState,
        listOf()
    )

    private val followViews = setOf(Activities.followViews)
    private val followedViews = GetViewsQuery(null, false, null, null, false, followed = true)

    @Test
    fun `i can follow a view, get it among my followed views and unfollow it`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView, basicSimpleLolView.copy(id = "2"))
            val id = basicSimpleWowView.id

            assertEquals(Either.Right(Unit), controller.followView("sanxei", id, followViews))
            assertEquals(
                Either.Right(null to listOf(basicSimpleWowView)),
                controller.getViews("sanxei", followViews, followedViews)
            )

            assertEquals(Either.Right(Unit), controller.unfollowView("sanxei", id, followViews))
            assertEquals(
                Either.Right(null to listOf()),
                controller.getViews("sanxei", followViews, followedViews)
            )
        }
    }

    @Test
    fun `followed views are only the followed ones even for someone who can get any view`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)

            assertEquals(
                Either.Right(ViewMetadata(0) to listOf()),
                controller.getViews(
                    "sanxei",
                    followViews + Activities.getAnyViews,
                    followedViews.copy(includeMetadata = true)
                )
            )
        }
    }

    @Test
    fun `following, unfollowing and getting the followed views need the follow views activity`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)
            val forbidden = Either.Left(NotEnoughPermissions("sanxei"))
            val otherActivities = setOf(Activities.getAnyViews, Activities.getOwnViews, Activities.editAnyView)

            assertEquals(forbidden, controller.followView("sanxei", basicSimpleWowView.id, otherActivities))
            assertEquals(forbidden, controller.unfollowView("sanxei", basicSimpleWowView.id, otherActivities))
            assertEquals(forbidden, controller.getViews("sanxei", otherActivities, followedViews))
        }
    }

    @Test
    fun `following, unfollowing and getting the followed views need a user`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)
            val unauthorized = Either.Left(NotAuthorized)

            assertEquals(unauthorized, controller.followView(null, basicSimpleWowView.id, followViews))
            assertEquals(unauthorized, controller.unfollowView(null, basicSimpleWowView.id, followViews))
            assertEquals(unauthorized, controller.getViews(null, followViews, followedViews))
        }
    }

    private val inviteActivities = setOf(Activities.editOwnView)
    private val acceptActivities = setOf(Activities.createViews)

    @Test
    fun `i can invite someone to my view and they join it`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)
            val id = basicSimpleWowView.id

            val token = controller.inviteToView("owner", id, inviteActivities).getOrNull()!!.token
            val operation = controller.acceptInvitation("sanxei", id, token, acceptActivities).getOrNull()

            assertEquals(EventType.VIEW_OWNER_TO_BE_JOINED, operation?.type)
            assertEquals(id, operation?.resourceId)
        }
    }

    @Test
    fun `inviting needs the edit own view activity and accepting the create a view one`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)
            val id = basicSimpleWowView.id
            val token = controller.inviteToView("owner", id, inviteActivities).getOrNull()!!.token

            assertEquals(
                Either.Left(NotEnoughPermissions("owner")),
                controller.inviteToView("owner", id, acceptActivities)
            )
            assertEquals(
                Either.Left(NotEnoughPermissions("sanxei")),
                controller.acceptInvitation("sanxei", id, token, inviteActivities)
            )
        }
    }

    @Test
    fun `someone who can edit any view can't invite to a view they don't own`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)

            assertEquals(
                Either.Left(NotEnoughPermissions("sanxei")),
                controller.inviteToView(
                    "sanxei", basicSimpleWowView.id, inviteActivities + Activities.editAnyView
                )
            )
        }
    }

    @Test
    fun `inviting and accepting need a user`() {
        runBlocking {
            val controller = controllerWithFollower(basicSimpleWowView)
            val id = basicSimpleWowView.id

            assertEquals(Either.Left(NotAuthorized), controller.inviteToView(null, id, inviteActivities))
            assertEquals(Either.Left(NotAuthorized), controller.acceptInvitation(null, id, "token", acceptActivities))
        }
    }
}
