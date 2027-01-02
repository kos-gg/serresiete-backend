package com.kos.sources.wow

import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.domain.WowData
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.domain.SearchedWowEntity
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowSummary
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.descriptors.elementNames
import kotlin.test.Test
import kotlin.test.assertEquals

class WowEntitySearcherTest {

    private suspend fun createSearcher(characters: List<WowEntity>, dataCaches: List<DataCache> = listOf()) =
        WowEntitySearcher(
            EntitiesInMemoryRepository().withState(EntitiesState(characters, listOf(), listOf())),
            DataCacheService(DataCacheInMemoryRepository().withState(dataCaches))
        )

    @Test
    fun `answers at most ten characters`() {
        runBlocking {
            val characters = List(12) { basicWowEntity.copy(id = it + 1L, name = "sanxei$it", blizzardId = it + 1L) }

            val result = createSearcher(characters).search("sanxei")

            assertEquals(10, result.size)
            assertEquals(SearchedWowEntity("sanxei0", "eu", "zuljin", null), result.first())
        }
    }

    @Test
    fun `summarizes the latest data of each character, and has no summary without readable data`() {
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

            assertEquals(
                listOf(
                    SearchedWowEntity("sanxei", "eu", "zuljin", WowSummary("Shaman", 3000.5)),
                    SearchedWowEntity("sanxeib", "eu", "zuljin", null),
                    SearchedWowEntity("sanxeic", "eu", "zuljin", null)
                ),
                createSearcher(characters, listOf(older, latest, unreadable)).search("sanxei")
            )
        }
    }

    @Test
    fun `the summary reads fields that the saved data has`() {
        val saved = WowData.serializer().descriptor.elementNames.toSet()

        assertEquals(setOf(), WowSummary.serializer().descriptor.elementNames.toSet() - saved)
    }
}
