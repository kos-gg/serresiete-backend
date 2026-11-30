package com.kos.datacache

import com.kos.datacache.domain.Data
import com.kos.datacache.domain.WowData
import com.kos.sources.wowclassic.toWowClassicProgressionData
import com.kos.views.Game
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.kos.datacache.domain.LolData
import com.kos.datacache.TestHelper.lolDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.ViewEntity
import com.kos.views.ViewsTestHelper.basicSimpleWowClassicView
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DataCacheServiceTest {

    //TODO - this class will need to be more exhaustive

    @Test
    fun `i can get wow data`() {
        runBlocking {
            val repo = DataCacheInMemoryRepository().withState(
                listOf(
                    wowDataCache,
                    wowDataCache.copy(entityId = 2, data = wowDataCache.data.replace(""""id": 1""", """"id": 2""")),
                    wowDataCache.copy(entityId = 3, data = wowDataCache.data.replace(""""id": 1""", """"id": 3"""))
                )
            )

            val data = createService(repo).getData(listOf(1, 3), oldFirst = true)
            assertEquals(2, data.size)
            assertEquals(listOf<Long>(1, 3), (data as List<WowData>).map { it.id })
        }
    }

    @Test
    fun `i can get lol data`() {
        runBlocking {
            val repo = DataCacheInMemoryRepository().withState(
                listOf(lolDataCache)
            )
            val data = createService(repo).getData(listOf(2), oldFirst = true)

            assertEquals(1, data.size)
            assertEquals(listOf(basicLolEntity.name), (data as List<LolData>).map { it.summonerName })
        }
    }

    @Test
    fun `i can verify that getting data returns the oldest cached data record stored`() {
        runBlocking {
            val repo = DataCacheInMemoryRepository().withState(
                listOf(
                    wowDataCache.copy(inserted = wowDataCache.inserted.minusHours(10)),
                    wowDataCache.copy(data = wowDataCache.data.replace(""""score": 0.0""", """"score": 1.0""")),
                )
            )
            val data = createService(repo).getData(listOf(1), oldFirst = true)
            assertEquals(1, data.size)
            assertEquals(listOf(0.0), (data as List<WowData>).map { it.score })
        }
    }

    @Test
    fun `i can get wow classic progression data`() {
        runBlocking {
            val progressionData = BlizzardMockHelper.getCharacterProfile(basicWowClassicEntity).getOrNull()!!
                .toWowClassicProgressionData(
                    "eu",
                    null,
                    emptyList(),
                    BlizzardMockHelper.getMopCharacterStats().getOrNull()!!,
                    BlizzardMockHelper.getMopCharacterSpecializations().getOrNull()!!
                )
            val repo = DataCacheInMemoryRepository().withState(
                listOf(wowDataCache.copy(data = Json.encodeToString<Data>(progressionData), game = Game.WOW_CLASSIC))
            )

            assertEquals(listOf<Data>(progressionData), createService(repo).getData(listOf(1), oldFirst = true))
        }
    }

    private suspend fun createService(dataCacheRepository: DataCacheInMemoryRepository): DataCacheService {
        val viewsRepository = ViewsInMemoryRepository()
            .withState(
                ViewsState(
                    listOf(basicSimpleWowClassicView.copy(entitiesIds = listOf(1))),
                    basicSimpleWowClassicView.entitiesIds.map {
                        ViewEntity(
                            it,
                            basicSimpleWowClassicView.id,
                            "alias"
                        )
                    }
                )
            )
        val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository, viewsRepository)
            .withState(
                EntitiesState(
                    listOf(),
                    listOf(basicWowClassicEntity, basicWowClassicEntity.copy(id = 2, blizzardId = 123)),
                    listOf()
                )
            )

        val eventsStore = EventStoreInMemory()


        return DataCacheService(
            dataCacheRepository,
            entitiesRepository,
            eventsStore
        )
    }

}