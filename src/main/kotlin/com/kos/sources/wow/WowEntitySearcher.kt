package com.kos.sources.wow

import com.kos.datacache.DataCacheService
import com.kos.entities.EntitySearcher
import com.kos.entities.domain.MAX_SEARCH_RESULTS
import com.kos.entities.domain.SearchedEntity
import com.kos.entities.domain.SearchedWowEntity
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowSummary
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.Game

class WowEntitySearcher(
    private val repo: EntitiesRepository,
    private val dataCacheService: DataCacheService
) : EntitySearcher {

    override suspend fun search(text: String): List<SearchedEntity> {
        val characters = repo.search(text, Game.WOW, MAX_SEARCH_RESULTS).filterIsInstance<WowEntity>()
        val summaries = dataCacheService.getLatestAs(characters.map { it.id }, Game.WOW, WowSummary.serializer())
        return characters.map { SearchedWowEntity(it.name, it.region, it.realm, summaries[it.id]) }
    }
}
