package com.kos.entities

import com.kos.datacache.repository.DataCacheInMemoryRepository
import arrow.core.Either
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.riot.RiotClient
import com.kos.datacache.BlizzardMockHelper
import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.TestHelper.outdatedDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.domain.WowData
import com.kos.datacache.domain.WowForeverData
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.RequestToBeSynced
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicLolEntity2
import com.kos.entities.EntitiesTestHelper.basicLolSummoner
import com.kos.entities.EntitiesTestHelper.basicPuuid
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequest2
import com.kos.entities.EntitiesTestHelper.emptyEntitiesState
import com.kos.entities.EntitiesTestHelper.gigaLolCharacterRequestList
import com.kos.entities.EntitiesTestHelper.gigaLolEntityList
import com.kos.entities.domain.*
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.views.Game
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.descriptors.elementNames
import org.mockito.Mockito.*
import org.mockito.kotlin.verifyNoInteractions
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

class EntitiesServiceTest {
    private val riotClient = mock(RiotClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)

    @Test
    fun `resolving two characters over an empty repository resolves both as new`() {
        runBlocking {
            val request1 =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm)
            val request2 = WowEntityRequest("kakarøna", basicWowEntity.region, basicWowEntity.realm)

            `when`(blizzardClient.getRetailProfile(request1.region, request1.realm, request1.name)).thenReturn(
                BlizzardMockHelper.getCharacterProfile(request1)
            )
            `when`(blizzardClient.getRetailProfile(request2.region, request2.realm, request2.name)).thenReturn(
                BlizzardMockHelper.getCharacterProfile(request2)
            )

            val entitiesService = createService(emptyEntitiesState)

            val request = listOf(request1, request2)
            val expected = ResolvedEntities(
                entities = listOf(request1 to null, request2 to null),
                existing = listOf(),
            )

            entitiesService.resolveEntities(request, Game.WOW)
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `resolving two characters over an empty wow classic repository resolves both as new`() {
        runBlocking {
            val mode = WowClassicMode.ERA
            val request1 =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm, mode = mode)
            val request2 = WowEntityRequest("kakarøna", basicWowEntity.region, basicWowEntity.realm, mode = mode)

            `when`(blizzardClient.getClassicProfile(mode, request1.region, request1.realm, request1.name)).thenReturn(
                BlizzardMockHelper.getCharacterProfile(request1)
            )
            `when`(blizzardClient.getClassicProfile(mode, request2.region, request2.realm, request2.name)).thenReturn(
                BlizzardMockHelper.getCharacterProfile(request2)
            )

            val entitiesService = createService(emptyEntitiesState)

            val request = listOf(request1, request2)

            val expected = ResolvedEntities(
                entities = listOf(request1 to null, request2 to null),
                existing = listOf(),
            )

            entitiesService.resolveEntities(request, Game.WOW_CLASSIC)
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `resolving a character that does not exist does not get inserted`() {
        runBlocking {
            val request1 =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm)
            val request2 = WowEntityRequest("kakarøna", basicWowEntity.region, basicWowEntity.realm)

            `when`(blizzardClient.getRetailProfile(request1.region, request1.realm, request1.name)).thenReturn(
                BlizzardMockHelper.getCharacterProfile(request1)
            )
            `when`(
                blizzardClient.getRetailProfile(request2.region, request2.realm, request2.name)
            ).thenReturn(Either.Left(NotFound))

            val entitiesService = createService(emptyEntitiesState)

            val request = listOf(request1, request2)
            val expected = ResolvedEntities(
                listOf(request1 to null),
                listOf()
            )

            entitiesService.resolveEntities(request, Game.WOW)
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `resolving a character with same blizzard id does not get inserted`() {
        runBlocking {
            val request = WowEntityRequest(
                basicWowClassicEntity.name,
                basicWowClassicEntity.region,
                basicWowClassicEntity.realm,
                mode = basicWowClassicEntity.mode
            )

            `when`(
                blizzardClient.getClassicProfile(
                    basicWowClassicEntity.mode,
                    basicWowClassicEntity.region,
                    basicWowClassicEntity.realm,
                    basicWowClassicEntity.name
                )
            )
                .thenReturn(
                    BlizzardMockHelper.getCharacterProfile(request)
                        .map { it.copy(id = basicWowClassicEntity.blizzardId) })

            val initialState = EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf())

            val entitiesService = createService(initialState)

            val expected = ResolvedEntities(
                listOf(),
                listOf(basicWowClassicEntity to null)
            )
            entitiesService.resolveEntities(listOf(request), Game.WOW_CLASSIC)
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `resolving a lof of characters where half exists half doesn't must split them correctly`() {
        runBlocking {
            val state = EntitiesState(listOf(), listOf(), gigaLolEntityList)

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

            val entitiesService = createService(state)
            val resolvedEntities = entitiesService.resolveEntities(gigaLolCharacterRequestList, Game.LOL)
            val expected = ResolvedEntities(
                entities = listOf(
                    LolEnrichedEntityRequest(
                        name = "sanxei7",
                        tag = "euw7",
                        puuid = "be5213a7-4546-4a94-86db-3f607cf0fa04",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei8",
                        tag = "euw8",
                        puuid = "7cf45999-05ef-4473-b245-2028e4169111",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei9",
                        tag = "euw9",
                        puuid = "262b2d4e-ba6c-4e3b-a13c-e168b278164f",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei10",
                        tag = "euw10",
                        puuid = "2f06cb6f-d9ac-4962-84a5-ca77c5376711",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei11",
                        tag = "euw11",
                        puuid = "e1d0d3d1-69b2-41b5-9951-161132b52912",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei12",
                        tag = "euw12",
                        puuid = "45fc6752-d210-44fd-a02a-cb146fc9d8ec",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null,
                    LolEnrichedEntityRequest(
                        name = "sanxei13",
                        tag = "euw13",
                        puuid = "68b7f23a-5c9d-4904-82b2-409322dd6713",
                        summonerIconId = 10,
                        summonerLevel = 200
                    ) to null
                ),
                existing = listOf(
                    LolEntity(
                        id = 0,
                        name = "sanxei0",
                        tag = "euw0",
                        puuid = "0",
                        summonerIcon = 0,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 1,
                        name = "sanxei1",
                        tag = "euw1",
                        puuid = "1",
                        summonerIcon = 1,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 2,
                        name = "sanxei2",
                        tag = "euw2",
                        puuid = "2",
                        summonerIcon = 2,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 3,
                        name = "sanxei3",
                        tag = "euw3",
                        puuid = "3",
                        summonerIcon = 3,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 4,
                        name = "sanxei4",
                        tag = "euw4",
                        puuid = "4",
                        summonerIcon = 4,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 5,
                        name = "sanxei5",
                        tag = "euw5",
                        puuid = "5",
                        summonerIcon = 5,
                        summonerLevel = 400
                    ) to null,
                    LolEntity(
                        id = 6,
                        name = "sanxei6",
                        tag = "euw6",
                        puuid = "6",
                        summonerIcon = 6,
                        summonerLevel = 400
                    ) to null
                )
            )

            resolvedEntities
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `it should skip inserting same league character even if he changed his name`() {
        runBlocking {

            val state = EntitiesState(listOf(), listOf(), listOf(basicLolEntity))
            val request = LolEntityRequest("R7 Disney Girl", "EUW")

            `when`(riotClient.getPUUIDByRiotId("R7 Disney Girl", "EUW")).thenReturn(Either.Right(basicPuuid))
            `when`(riotClient.getSummonerByPuuid("1")).thenReturn(Either.Right(basicLolSummoner))

            val entitiesService = createService(state)
            val expected = ResolvedEntities(
                listOf(),
                listOf()
            )

            val resolvedEntities = entitiesService.resolveEntities(listOf(request), Game.LOL)
            resolvedEntities
                .let { res -> assertResolvedEntities(expected, res) }
        }
    }

    @Test
    fun `i can get a wow character`() {
        runBlocking {
            val initialState = EntitiesState(listOf(basicWowEntity), listOf(), listOf())

            val entitiesService = createService(initialState)

            assertEquals(basicWowEntity, entitiesService.get(basicWowEntity.id, Game.WOW))
        }
    }

    @Test
    fun `i can get a lol character`() {
        runBlocking {
            val initialState = EntitiesState(listOf(), listOf(), listOf(basicLolEntity))
            val entitiesService = createService(initialState)

            assertEquals(basicLolEntity, entitiesService.get(basicLolEntity.id, Game.LOL))
        }
    }

    @Test
    fun `i can get all wow characters`() {
        runBlocking {
            val initialState = EntitiesState(
                listOf(basicWowEntity),
                listOf(),
                listOf(basicLolEntity)
            )

            val entitiesService = createService(initialState)
            assertEquals(listOf(basicWowEntity), entitiesService.get(Game.WOW))
        }
    }

    @Test
    fun `i can get all lol characters`() {
        runBlocking {
            val initialState = EntitiesState(
                listOf(basicWowEntity),
                listOf(),
                listOf(basicLolEntity)
            )

            val entitiesService = createService(initialState)
            assertEquals(listOf(basicLolEntity), entitiesService.get(Game.LOL))
        }
    }

    @Test
    fun `given a request of create entity return a list of pairs with Ids and the alias propagated`() {
        runBlocking {
            val alias = "kako"
            val alias2 = "sancho"
            val initialState = EntitiesState(
                listOf(),
                listOf(),
                listOf(basicLolEntity)
            )
            val entitiesService = createService(initialState)

            val request = LolEntityRequest(basicLolEntity.name, basicLolEntity.tag, alias)
            val requestNotInState = LolEntityRequest(basicLolEntity2.name, basicLolEntity2.tag, alias2)

            `when`(riotClient.getPUUIDByRiotId(basicLolEntity2.name, basicLolEntity2.tag)).thenReturn(
                Either.Right(
                    basicLolEntity2.puuid
                )
            )

            `when`(riotClient.getSummonerByPuuid(basicLolEntity2.puuid)).thenReturn(
                Either.Right(
                    LolSummoner(basicLolEntity2.puuid, basicLolEntity2.summonerIcon, basicLolEntity2.summonerLevel)
                )
            )

            val insertRequest = LolEnrichedEntityRequest(
                name = basicLolEntity2.name,
                tag = basicLolEntity2.tag,
                puuid = basicLolEntity2.puuid,
                summonerIconId = basicLolEntity2.summonerIcon,
                summonerLevel = basicLolEntity2.summonerLevel
            )

            val expected = ResolvedEntities(
                listOf(insertRequest to alias2),
                listOf(basicLolEntity to alias),
            )
            val result = entitiesService.resolveEntities(listOf(request, requestNotInState), Game.LOL)

            result
                .let { res ->
                    assertResolvedEntities(expected, res)
                    assertEquals(expected.entities.map { it.second }, res.entities.map { it.second })
                    assertEquals(expected.existing.map { it.second }, res.existing.map { it.second })
                }

        }
    }

    @Test
    fun `exists merges characters confirmed by the repository and by the third party into exist`() {
        runBlocking {
            `when`(
                blizzardClient.getRetailProfile(basicWowRequest2.region, basicWowRequest2.realm, basicWowRequest2.name)
            ).thenReturn(BlizzardMockHelper.getCharacterProfile(basicWowRequest2))

            val entitiesService = createService(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))

            val res = entitiesService.exists(listOf(basicWowRequest, basicWowRequest2), Game.WOW)

            assertEquals(
                setOf(basicWowRequest.toResponse(), basicWowRequest2.toResponse()),
                res.exist.toSet()
            )
            assertEquals(listOf(), res.nonExisting)
        }
    }

    @Test
    fun `exists recognises a stored wow character requested with an alias`() {
        runBlocking {
            val entitiesService = createService(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))

            val res = entitiesService.exists(listOf(basicWowRequest.copy(alias = "kaka")), Game.WOW)

            assertEquals(listOf(basicWowRequest.toResponse()), res.exist)
            assertEquals(listOf(), res.nonExisting)
            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `exists reports characters that don't exist anywhere as nonExisting`() {
        runBlocking {
            `when`(
                blizzardClient.getRetailProfile(basicWowRequest.region, basicWowRequest.realm, basicWowRequest.name)
            ).thenReturn(Either.Left(NotFound))

            val entitiesService = createService(emptyEntitiesState)

            val res = entitiesService.exists(listOf(basicWowRequest), Game.WOW)

            assertEquals(listOf(), res.exist)
            assertEquals(listOf(basicWowRequest.toResponse()), res.nonExisting)
        }
    }

    @Test
    fun `exists reports a character as unchecked instead of nonExisting when blizzard can't be reached`() {
        runBlocking {
            `when`(
                blizzardClient.getRetailProfile(basicWowRequest.region, basicWowRequest.realm, basicWowRequest.name)
            ).thenReturn(Either.Left(TimeoutError("Request timeout has expired")))

            val entitiesService = createService(emptyEntitiesState)

            val res = entitiesService.exists(listOf(basicWowRequest), Game.WOW)

            assertEquals(listOf(), res.exist)
            assertEquals(listOf(), res.nonExisting)
            assertEquals(listOf(basicWowRequest.toResponse()), res.unchecked)
        }
    }

    @Test
    fun `getOrSync requests a sync without data for an entity we don't track`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val entitiesService = createServiceWithCache(emptyEntitiesState, listOf(), eventStore)

            val result = entitiesService.getOrSync(basicWowRequest to Game.WOW, "owner")

            val event = eventStore.state().single().event
            assertEquals(Event("/entity/-1", event.operationId, RequestToBeSynced(basicWowRequest, Game.WOW), "owner"), event)
            assertEquals(EntityDataResponse(null, Operation(event.operationId, EventType.REQUEST_TO_BE_SYNCED)), result)
        }
    }

    @Test
    fun `getOrSync requests a sync without data for a tracked entity with nothing cached`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val entitiesService =
                createServiceWithCache(EntitiesState(listOf(basicWowEntity), listOf(), listOf()), listOf(), eventStore)

            val result = entitiesService.getOrSync(basicWowRequest to Game.WOW, "owner")

            val event = eventStore.state().single().event
            assertEquals("/entity/${basicWowEntity.id}", event.aggregateRoot)
            assertEquals(EntityDataResponse(null, Operation(event.operationId, EventType.REQUEST_TO_BE_SYNCED)), result)
        }
    }

    @Test
    fun `getOrSync returns the latest cached data and requests a sync when it is too old`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val entitiesService = createServiceWithCache(
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(outdatedDataCache, outdatedDataCache.copy(inserted = outdatedDataCache.inserted.minusHours(1))),
                eventStore
            )

            val result = entitiesService.getOrSync(basicWowRequest to Game.WOW, "owner")

            val event = eventStore.state().single().event
            assertEquals("/entity/${basicWowEntity.id}", event.aggregateRoot)
            assertEquals(Operation(event.operationId, EventType.REQUEST_TO_BE_SYNCED), result.operation)
            assertEquals(basicWowEntity.id, (result.data as WowData).id)
        }
    }

    @Test
    fun `getOrSync returns the cached data without requesting a sync when it is fresh`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val entitiesService = createServiceWithCache(
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(wowDataCache),
                eventStore
            )

            val result = entitiesService.getOrSync(basicWowRequest to Game.WOW, "owner")

            assertEquals(listOf(), eventStore.state())
            assertEquals(null, result.operation)
            assertEquals(basicWowEntity.id, (result.data as WowData).id)
        }
    }

    private suspend fun createServiceWithCache(
        entitiesState: EntitiesState,
        dataCaches: List<DataCache>,
        eventStore: EventStoreInMemory
    ): EntitiesService {
        val dataCacheRepository = DataCacheInMemoryRepository().withState(dataCaches)
        val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository).withState(entitiesState)
        return EntitiesService(entitiesRepository, mock(), DataCacheService(dataCacheRepository), eventStore)
    }

    private suspend fun createService(entitiesState: EntitiesState): EntitiesService {
        val entitiesRepository = EntitiesInMemoryRepository().withState(entitiesState)

        val entitiesResolverProvider = EntityResolverProvider(
            wowResolver = WowEntityResolver(entitiesRepository, blizzardClient),
            wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient),
            lolResolver = LolEntityResolver(entitiesRepository, riotClient),
            wowForeverResolver = mock()
        )

        return EntitiesService(entitiesRepository, entitiesResolverProvider, DataCacheService(DataCacheInMemoryRepository()), EventStoreInMemory())
    }

    private fun assertResolvedEntities(expected: ResolvedEntities, actual: ResolvedEntities) {
        assertEquals(expected.entities.size, actual.entities.size)
        assertEquals(expected.existing, actual.existing)
    }

    @Test
    fun `the latest data of an entity comes with the date of its last sync and starts no sync`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val entitiesService = createServiceWithCache(
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(outdatedDataCache),
                eventStore
            )

            val result = entitiesService.getLatestData(basicWowRequest, Game.WOW)

            assertEquals(basicWowEntity.id, (result?.data as WowData).id)
            assertEquals(outdatedDataCache.inserted, result.lastSyncedAt)
            assertEquals(listOf(), eventStore.state())
        }
    }

    @Test
    fun `an entity that is unknown or was never synced has no latest data`() {
        runBlocking {
            val entitiesService = createServiceWithCache(
                EntitiesState(listOf(basicWowEntity), listOf(), listOf()),
                listOf(),
                EventStoreInMemory()
            )

            assertEquals(null, entitiesService.getLatestData(basicWowRequest, Game.WOW))
            assertEquals(null, entitiesService.getLatestData(basicWowRequest2, Game.WOW))
        }
    }

    @Test
    fun `searching wow characters answers at most ten`() {
        runBlocking {
            val characters = List(12) { basicWowEntity.copy(id = it + 1L, name = "sanxei$it", blizzardId = it + 1L) }
            val entitiesService = createService(EntitiesState(characters, listOf(), listOf()))

            val result = entitiesService.searchWow("sanxei")

            assertEquals(10, result.records.size)
            assertEquals(SearchedWowEntity("sanxei0", "eu", "zuljin", null), result.records.first())
        }
    }

    @Test
    fun `searching wow forever characters takes the first word as the name and the rest as the surname`() {
        runBlocking {
            val tarde = WowForeverEntity(1, "sanxei", "tarde", "eu", 1)
            val pronto = WowForeverEntity(2, "sanxei", "pronto", "eu", 2)
            val entitiesService =
                createService(EntitiesState(listOf(), listOf(), listOf(), listOf(tarde, pronto)))

            suspend fun search(text: String) = entitiesService.searchWowForever(text).records

            val foundTarde = SearchedWowForeverEntity("sanxei", "tarde", "eu", null)
            val foundPronto = SearchedWowForeverEntity("sanxei", "pronto", "eu", null)

            assertEquals(listOf(foundTarde, foundPronto), search("san"))
            assertEquals(listOf(foundPronto), search("sanxei  pr"))
            assertEquals(listOf(), search("tarde"))
        }
    }

    @Test
    fun `searching wow characters summarizes their latest data, and has no summary without readable data`() {
        runBlocking {
            val characters = listOf("sanxei", "sanxeib", "sanxeic").mapIndexed { index, name ->
                basicWowEntity.copy(id = index + 1L, name = name, blizzardId = index + 1L)
            }
            val latest = wowDataCache.copy(
                entityId = 1,
                data = """{"type":"wow","class":"Shaman","score":3000.5,"spec":7}"""
            )
            val older = latest.copy(
                data = """{"class":"Shaman","score":1.0}""",
                inserted = latest.inserted.minusHours(1)
            )
            val unreadable = latest.copy(entityId = 2, data = """{"type":"wow","class":"Shaman"}""")
            val entitiesService = createServiceWithCache(
                EntitiesState(characters, listOf(), listOf()),
                listOf(older, latest, unreadable),
                EventStoreInMemory()
            )

            assertEquals(
                listOf(
                    SearchedWowEntity("sanxei", "eu", "zuljin", WowSummary("Shaman", 3000.5)),
                    SearchedWowEntity("sanxeib", "eu", "zuljin", null),
                    SearchedWowEntity("sanxeic", "eu", "zuljin", null)
                ),
                entitiesService.searchWow("sanxei").records
            )
        }
    }

    @Test
    fun `searching wow forever characters summarizes their latest data`() {
        runBlocking {
            val data = """{"type":"wow_forever","characterClass":"Mage","level":59,"ruleset":"PvP","items":[]}"""
            val entitiesService = createServiceWithCache(
                EntitiesState(
                    listOf(), listOf(), listOf(), listOf(WowForeverEntity(1, "sanxei", "tarde", "eu", 1))
                ),
                listOf(wowDataCache.copy(entityId = 1, data = data, game = Game.WOW_FOREVER)),
                EventStoreInMemory()
            )

            assertEquals(
                listOf(SearchedWowForeverEntity("sanxei", "tarde", "eu", WowForeverSummary("Mage", 59, "PvP"))),
                entitiesService.searchWowForever("sanxei").records
            )
        }
    }

    @Test
    fun `the summaries read the fields that the saved data has`() {
        val wow = WowData.serializer().descriptor.elementNames.toSet()
        val wowForever = WowForeverData.serializer().descriptor.elementNames.toSet()

        assertEquals(setOf(), WowSummary.serializer().descriptor.elementNames.toSet() - wow)
        assertEquals(setOf(), WowForeverSummary.serializer().descriptor.elementNames.toSet() - wowForever)
    }
}
