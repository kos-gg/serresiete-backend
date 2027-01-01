package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game

data class EntitiesState(
    val wowEntities: List<WowEntity>,
    val wowClassicEntities: List<WowEntity>,
    val lolEntities: List<LolEntity>,
    val wowForeverEntities: List<WowForeverEntity> = emptyList()
)

interface EntitiesRepository : WithState<EntitiesState, EntitiesRepository> {

    //TODO: insert should be on conflict do nothing so we can avoid the select all + diff on service
    suspend fun insert(entities: List<InsertEntityRequest>, game: Game): List<Entity>
    suspend fun update(id: Long, entity: InsertEntityRequest, game: Game): Int
    suspend fun get(id: Long, game: Game): Entity?
    suspend fun get(request: EntityRequest, game: Game): Entity?
    suspend fun get(game: Game): List<Entity>
    suspend fun getEntitiesOlderThan(game: Game, olderThanMinutes: Long, maxEntities: Int): List<Entity>
    suspend fun get(entity: InsertEntityRequest, game: Game): Entity?
    suspend fun getViewsFromEntity(id: Long, game: Game?): List<String>
    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse
    suspend fun searchWow(namePrefix: String, limit: Int): List<WowEntity>
    suspend fun searchWowForever(namePrefix: String, surnamePrefix: String, limit: Int): List<WowForeverEntity>
    suspend fun delete(id: Long): Unit
}