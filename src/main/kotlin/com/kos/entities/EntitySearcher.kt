package com.kos.entities

import com.kos.entities.domain.SearchedEntity

interface EntitySearcher {
    suspend fun search(text: String): List<SearchedEntity>
}
