package com.kos.sources.wowforever

import com.kos.datacache.DataCache
import com.kos.datacache.DataCacheService
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.domain.WowForeverData
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.domain.SearchedWowForeverEntity
import com.kos.entities.domain.WowForeverEntity
import com.kos.entities.domain.WowForeverSummary
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.Game
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.descriptors.elementNames
import kotlin.test.Test
import kotlin.test.assertEquals

class WowForeverEntitySearcherTest {
    private val tarde = WowForeverEntity(1, "sanxei", "tarde", "eu", 1)
    private val pronto = WowForeverEntity(2, "sanxei", "pronto", "eu", 2)

    private suspend fun createSearcher(characters: List<WowForeverEntity>, dataCaches: List<DataCache> = listOf()) =
        WowForeverEntitySearcher(
            EntitiesInMemoryRepository().withState(EntitiesState(listOf(), listOf(), listOf(), characters)),
            DataCacheService(DataCacheInMemoryRepository().withState(dataCaches))
        )

    @Test
    fun `takes the first word as the name and the rest as the surname`() {
        runBlocking {
            val searcher = createSearcher(listOf(tarde, pronto))
            val foundTarde = SearchedWowForeverEntity("sanxei", "tarde", "eu", null)
            val foundPronto = SearchedWowForeverEntity("sanxei", "pronto", "eu", null)

            assertEquals(listOf(foundTarde, foundPronto), searcher.search("san"))
            assertEquals(listOf(foundPronto), searcher.search("sanxei  pr"))
            assertEquals(listOf(), searcher.search("tarde"))
        }
    }

    @Test
    fun `summarizes the latest data of each character`() {
        runBlocking {
            val data = """{"type":"wow_forever","characterClass":"Mage","level":59,"ruleset":"PvP","items":[]}"""
            val dataCache = wowDataCache.copy(entityId = 1, data = data, game = Game.WOW_FOREVER)

            assertEquals(
                listOf(SearchedWowForeverEntity("sanxei", "tarde", "eu", WowForeverSummary("Mage", 59, "PvP"))),
                createSearcher(listOf(tarde), listOf(dataCache)).search("sanxei")
            )
        }
    }

    @Test
    fun `the summary reads fields that the saved data has`() {
        val saved = WowForeverData.serializer().descriptor.elementNames.toSet()

        assertEquals(setOf(), WowForeverSummary.serializer().descriptor.elementNames.toSet() - saved)
    }
}
