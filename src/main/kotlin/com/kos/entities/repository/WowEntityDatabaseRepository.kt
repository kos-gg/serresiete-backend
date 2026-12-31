package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class WowEntityDatabaseRepository(private val db: Database) :
    GameEntityRepository,
    WithState<List<WowEntity>, WowEntityDatabaseRepository> {

    private object WowEntities : Table("wow_entities") {
        val id = long("id").references(EntitiesDatabaseRepository.Entities.id, onDelete = ReferenceOption.CASCADE)
        val name = text("name")
        val realm = text("realm")
        val region = text("region")
        val blizzardId = long("blizzard_id")

        override val primaryKey = PrimaryKey(id)
    }

    private fun resultRowToEntity(row: ResultRow) = WowEntity(
        row[WowEntities.id],
        row[WowEntities.name],
        row[WowEntities.region],
        row[WowEntities.realm],
        row[WowEntities.blizzardId]
    )

    override suspend fun insert(entities: List<InsertEntityRequest>): List<Entity> {
        val charsToInsert = entities.map { request ->
            require(request is WowEntityRequest) { "problem inserting $request for WOW" }
            request.copy(name = request.name.lowercase()).toEntity(selectNextId(db))
        }
        return ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(charsToInsert) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowEntities.batchInsert(charsToInsert) {
                this[WowEntities.id] = it.id
                this[WowEntities.name] = it.name
                this[WowEntities.region] = it.region
                this[WowEntities.realm] = it.realm
                this[WowEntities.blizzardId] = checkNotNull(it.blizzardId) { "problem inserting $it for WOW: missing blizzard id" }
            }.map { resultRowToEntity(it) }
        }
    }

    override suspend fun update(id: Long, entity: InsertEntityRequest): Int =
        ioTransaction(db) {
            when (entity) {
                is WowEntityRequest -> WowEntities.update({ WowEntities.id eq id }) {
                    it[name] = entity.name.lowercase()
                    it[region] = entity.region
                    it[realm] = entity.realm
                    entity.blizzardId?.let { blizzardIdValue -> it[blizzardId] = blizzardIdValue }
                }

                else -> throw IllegalArgumentException("problem updating $id: $entity for WOW")
            }
        }

    override suspend fun get(id: Long): Entity? = ioTransaction(db) {
        WowEntities.selectAll().where { WowEntities.id.eq(id) }.singleOrNull()?.let { resultRowToEntity(it) }
    }

    override suspend fun get(request: EntityRequest): Entity? = ioTransaction(db) {
        request as WowEntityRequest
        WowEntities.selectAll().where {
            WowEntities.name.eq(request.name.lowercase())
                .and(WowEntities.realm.eq(request.realm))
                .and(WowEntities.region.eq(request.region))
        }.map { resultRowToEntity(it) }.singleOrNull()
    }

    override suspend fun get(entity: InsertEntityRequest): Entity? = ioTransaction(db) {
        entity as WowEntityRequest
        val query = if (entity.blizzardId != null) {
            WowEntities.selectAll().where {
                WowEntities.blizzardId.eq(entity.blizzardId).and(WowEntities.region.eq(entity.region))
            }
        } else {
            WowEntities.selectAll().where {
                WowEntities.name.eq(entity.name.lowercase())
                    .and(WowEntities.realm.eq(entity.realm))
                    .and(WowEntities.region.eq(entity.region))
            }
        }
        query.map { resultRowToEntity(it) }.singleOrNull()
    }

    override suspend fun getAll(): List<Entity> = ioTransaction(db) {
        WowEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun getOlderThan(olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        ioTransaction(db) {
            entitiesOlderThanQuery(WowEntities.id, Game.WOW, olderThanMinutes, ::resultRowToEntity, maxEntities)
        }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        ioTransaction(db) {
            trackedEntitiesQuery(WowEntities.id, WowEntities.name, query, ::resultRowToEntity)
        }

    suspend fun search(namePrefix: String, limit: Int): List<WowEntity> = ioTransaction(db) {
        val literal = LikePattern.ofLiteral(namePrefix.lowercase())
        WowEntities.selectAll()
            .where { WowEntities.name like literal.copy(pattern = "${literal.pattern}%") }
            .orderBy(
                WowEntities.name.charLength() to SortOrder.ASC,
                WowEntities.name to SortOrder.ASC,
                WowEntities.id to SortOrder.ASC
            )
            .limit(limit)
            .map { resultRowToEntity(it) }
    }

    override suspend fun state(): List<WowEntity> = ioTransaction(db) {
        WowEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun withState(initialState: List<WowEntity>): WowEntityDatabaseRepository {
        ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(initialState) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowEntities.batchInsert(initialState) {
                this[WowEntities.id] = it.id
                this[WowEntities.name] = it.name.lowercase()
                this[WowEntities.region] = it.region
                this[WowEntities.realm] = it.realm
                this[WowEntities.blizzardId] = checkNotNull(it.blizzardId) { "problem inserting $it for WOW: missing blizzard id" }
            }
        }
        //This needs to be done to consume serial ids. Could be done in a different way but I don't dislike it.
        initialState.forEach { _ -> selectNextId(db) }
        return this
    }
}
