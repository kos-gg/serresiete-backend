package com.kos.sources.wowforever

import com.kos.datacache.DataCacheService
import com.kos.entities.EntitySearcher
import com.kos.entities.domain.MAX_SEARCH_RESULTS
import com.kos.entities.domain.SearchedEntity
import com.kos.entities.domain.SearchedWowForeverEntity
import com.kos.entities.domain.WowForeverEntity
import com.kos.entities.domain.WowForeverSummary
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.Game

class WowForeverEntitySearcher(
    private val repo: EntitiesRepository,
    private val dataCacheService: DataCacheService
) : EntitySearcher {

    override suspend fun search(text: String): List<SearchedEntity> {
        val characters = repo.search(text, Game.WOW_FOREVER, MAX_SEARCH_RESULTS).filterIsInstance<WowForeverEntity>()
        val summaries =
            dataCacheService.getLatestAs(characters.map { it.id }, Game.WOW_FOREVER, WowForeverSummary.serializer())
        return characters.map { SearchedWowForeverEntity(it.name, it.surname, it.region, summaries[it.id]) }
    }
}
