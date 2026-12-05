package com.kos.datacache

import com.kos.datacache.domain.Data
import com.kos.datacache.domain.WowData
import com.kos.views.Game
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.kos.datacache.domain.LolData
import com.kos.datacache.TestHelper.lolDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.domain.withAlias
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

            val data = createService(repo).getData(listOf<Long>(1, 3).map { it.withAlias(null) }, oldFirst = true).map { it.value }
            assertEquals(2, data.size)
            assertEquals(listOf<Long>(1, 3), data.map { (it as WowData).id })
        }
    }

    @Test
    fun `i can get lol data`() {
        runBlocking {
            val repo = DataCacheInMemoryRepository().withState(
                listOf(lolDataCache)
            )
            val data = createService(repo).getData(listOf(2L.withAlias(null)), oldFirst = true).map { it.value }

            assertEquals(1, data.size)
            assertEquals(listOf(basicLolEntity.name), data.map { (it as LolData).summonerName })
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
            val data = createService(repo).getData(listOf(1L.withAlias(null)), oldFirst = true).map { it.value }
            assertEquals(1, data.size)
            assertEquals(listOf(0.0), data.map { (it as WowData).score })
        }
    }

    @Test
    fun `getLatest returns the newest record parsed and whether it is too old`() {
        runBlocking {
            val repo = DataCacheInMemoryRepository().withState(
                listOf(
                    TestHelper.outdatedDataCache,
                    TestHelper.outdatedDataCache.copy(inserted = TestHelper.outdatedDataCache.inserted.minusHours(1))
                )
            )

            val latest = createService(repo).getLatest(1)

            assertEquals(true, latest?.isTooOld)
            assertEquals(1L, (latest?.data as WowData).id)
        }
    }

    @Test
    fun `getLatest returns nothing when the entity has no cached data`() {
        runBlocking {
            assertEquals(null, createService(DataCacheInMemoryRepository()).getLatest(1))
        }
    }

    private fun createService(dataCacheRepository: DataCacheInMemoryRepository) = DataCacheService(dataCacheRepository)

}
