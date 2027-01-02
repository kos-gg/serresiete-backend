package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class LolEntityDatabaseRepository(private val db: Database) :
    GameEntityRepository,
    WithState<List<LolEntity>, LolEntityDatabaseRepository> {

    private object LolEntities : Table("lol_entities") {
        val id = long("id").references(EntitiesDatabaseRepository.Entities.id, onDelete = ReferenceOption.CASCADE)
        val name = text("name")
        val tag = text("tag")
        val puuid = text("puuid")
        val summonerIcon = integer("summoner_icon")
        val summonerLevel = integer("summoner_level")

        override val primaryKey = PrimaryKey(id)
    }

    private fun resultRowToEntity(row: ResultRow) = LolEntity(
        row[LolEntities.id],
        row[LolEntities.name],
        row[LolEntities.tag],
        row[LolEntities.puuid],
        row[LolEntities.summonerIcon],
        row[LolEntities.summonerLevel]
    )

    override suspend fun insert(entities: List<InsertEntityRequest>): List<Entity> {
        val charsToInsert = entities.map { request ->
            require(request is LolEnrichedEntityRequest) { "problem inserting $request for LOL" }
            LolEntity(
                selectNextId(db),
                request.name,
                request.tag,
                request.puuid,
                request.summonerIconId,
                request.summonerLevel
            )
        }
        return ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(charsToInsert) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            LolEntities.batchInsert(charsToInsert) {
                this[LolEntities.id] = it.id
                this[LolEntities.name] = it.name
                this[LolEntities.tag] = it.tag
                this[LolEntities.puuid] = it.puuid
                this[LolEntities.summonerIcon] = it.summonerIcon
                this[LolEntities.summonerLevel] = it.summonerLevel
            }.map { resultRowToEntity(it) }
        }
    }

    override suspend fun update(id: Long, entity: InsertEntityRequest): Int =
        ioTransaction(db) {
            when (entity) {
                is LolEnrichedEntityRequest -> LolEntities.update({ LolEntities.id eq id }) {
                    it[name] = entity.name
                    it[tag] = entity.tag
                    it[puuid] = entity.puuid
                    it[summonerIcon] = entity.summonerIconId
                    it[summonerLevel] = entity.summonerLevel
                }

                else -> throw IllegalArgumentException("problem updating $id: $entity for LOL")
            }
        }

    override suspend fun get(id: Long): Entity? = ioTransaction(db) {
        LolEntities.selectAll().where { LolEntities.id.eq(id) }.singleOrNull()?.let { resultRowToEntity(it) }
    }

    override suspend fun get(request: EntityRequest): Entity? = ioTransaction(db) {
        request as LolEntityRequest
        LolEntities.selectAll().where {
            LolEntities.tag.eq(request.tag)
                .and(LolEntities.name.eq(request.name))
        }.map { resultRowToEntity(it) }.singleOrNull()
    }

    override suspend fun get(entity: InsertEntityRequest): Entity? = ioTransaction(db) {
        entity as LolEnrichedEntityRequest
        LolEntities.selectAll().where {
            LolEntities.puuid.eq(entity.puuid)
        }.map { resultRowToEntity(it) }.singleOrNull()
    }

    override suspend fun getAll(): List<Entity> = ioTransaction(db) {
        LolEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun getOlderThan(olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        ioTransaction(db) {
            entitiesOlderThanQuery(LolEntities.id, Game.LOL, olderThanMinutes, ::resultRowToEntity, maxEntities)
        }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        ioTransaction(db) {
            trackedEntitiesQuery(LolEntities.id, LolEntities.name, query, ::resultRowToEntity)
        }

    // In name#tag, the text before # is the start of the name and the rest, if any, the start of the tag.
    override suspend fun search(text: String, limit: Int): List<Entity> = ioTransaction(db) {
        searchQuery(
            LolEntities.id,
            listOf(LolEntities.name, LolEntities.tag),
            LolEntities.name.lowerCase().startsWith(text.substringBefore('#').trim())
                .and(LolEntities.tag.lowerCase().startsWith(text.substringAfter('#', "").trim())),
            limit,
            ::resultRowToEntity
        )
    }

    override suspend fun state(): List<LolEntity> = ioTransaction(db) {
        LolEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun withState(initialState: List<LolEntity>): LolEntityDatabaseRepository {
        ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(initialState) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            LolEntities.batchInsert(initialState) {
                this[LolEntities.id] = it.id
                this[LolEntities.name] = it.name
                this[LolEntities.tag] = it.tag
                this[LolEntities.puuid] = it.puuid
                this[LolEntities.summonerIcon] = it.summonerIcon
                this[LolEntities.summonerLevel] = it.summonerLevel
            }
        }
        //This needs to be done to consume serial ids. Could be done in a different way but I don't dislike it.
        initialState.forEach { _ -> selectNextId(db) }
        return this
    }
}
