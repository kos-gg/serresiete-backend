package com.kos.sources.wow

import com.kos.datacache.DataCacheService
import com.kos.entities.EntitySearcher
import com.kos.entities.domain.MAX_SEARCH_RESULTS
import com.kos.entities.domain.SearchedEntity
import com.kos.entities.domain.SearchedWowEntity
import com.kos.entities.domain.WowSummary
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.Game

class WowEntitySearcher(
    private val repo: EntitiesRepository,
    private val dataCacheService: DataCacheService
) : EntitySearcher {

    override suspend fun search(text: String): List<SearchedEntity> {
        val characters = repo.searchWow(text, MAX_SEARCH_RESULTS)
        val summaries = dataCacheService.getLatestAs(characters.map { it.id }, Game.WOW, WowSummary.serializer())
        return characters.map { SearchedWowEntity(it.name, it.region, it.realm, summaries[it.id]) }
    }
}
