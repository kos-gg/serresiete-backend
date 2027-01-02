package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import com.kos.common.ioTransaction

class WowClassicEntityDatabaseRepository(private val db: Database) :
    GameEntityRepository,
    WithState<List<WowEntity>, WowClassicEntityDatabaseRepository> {

    private object WowClassicEntities : Table("wow_classic_entities") {
        val id = long("id").references(EntitiesDatabaseRepository.Entities.id, onDelete = ReferenceOption.CASCADE)
        val name = text("name")
        val realm = text("realm")
        val region = text("region")
        val blizzardId = long("blizzard_id")
        val mode = enumerationByName<WowClassicMode>("mode", 32)

        override val primaryKey = PrimaryKey(id)
    }

    private fun resultRowToEntity(row: ResultRow) = WowEntity(
        row[WowClassicEntities.id],
        row[WowClassicEntities.name],
        row[WowClassicEntities.region],
        row[WowClassicEntities.realm],
        row[WowClassicEntities.blizzardId],
        row[WowClassicEntities.mode]
    )

    override suspend fun insert(entities: List<InsertEntityRequest>): List<Entity> {
        val charsToInsert = entities.map { request ->
            require(request is WowEntityRequest) { "problem inserting $request for WOW_CLASSIC" }
            request.copy(name = request.name.lowercase(), mode = request.classicMode).toEntity(selectNextId(db))
        }
        return ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(charsToInsert) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowClassicEntities.batchInsert(charsToInsert) {
                this[WowClassicEntities.id] = it.id
                this[WowClassicEntities.name] = it.name
                this[WowClassicEntities.region] = it.region
                this[WowClassicEntities.realm] = it.realm
                this[WowClassicEntities.blizzardId] = it.blizzardId
                this[WowClassicEntities.mode] = it.classicMode
            }.map { resultRowToEntity(it) }
        }
    }

    override suspend fun update(id: Long, entity: InsertEntityRequest): Int =
        ioTransaction(db) {
            when (entity) {
                is WowEntityRequest -> WowClassicEntities.update({ WowClassicEntities.id eq id }) {
                    it[name] = entity.name.lowercase()
                    it[region] = entity.region
                    it[realm] = entity.realm
                    entity.blizzardId?.let { blizzardIdValue -> it[blizzardId] = blizzardIdValue }
                }

                else -> throw IllegalArgumentException("problem updating $id: $entity for WOW_CLASSIC")
            }
        }

    override suspend fun get(id: Long): Entity? = ioTransaction(db) {
        WowClassicEntities.selectAll().where { WowClassicEntities.id.eq(id) }.singleOrNull()
            ?.let { resultRowToEntity(it) }
    }

    override suspend fun get(request: EntityRequest): Entity? = ioTransaction(db) {
        request as WowEntityRequest
        WowClassicEntities.selectAll().where { sameCharacter(request) }
            .orderBy(WowClassicEntities.id, SortOrder.DESC)
            .limit(1)
            .map { resultRowToEntity(it) }
            .singleOrNull()
    }

    override suspend fun get(entity: InsertEntityRequest): Entity? = ioTransaction(db) {
        entity as WowEntityRequest
        val query = if (entity.blizzardId != null) {
            WowClassicEntities.selectAll().where {
                WowClassicEntities.blizzardId.eq(entity.blizzardId)
                    .and(WowClassicEntities.mode.eq(entity.classicMode))
            }
        } else {
            WowClassicEntities.selectAll().where { sameCharacter(entity) }
        }
        query.map { resultRowToEntity(it) }.singleOrNull()
    }

    private fun sameCharacter(request: WowEntityRequest): Op<Boolean> =
        WowClassicEntities.name.eq(request.name.lowercase())
            .and(WowClassicEntities.realm.eq(request.realm))
            .and(WowClassicEntities.region.eq(request.region))
            .and(WowClassicEntities.mode.eq(request.classicMode))

    override suspend fun getAll(): List<Entity> = ioTransaction(db) {
        WowClassicEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun getOlderThan(olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        ioTransaction(db) {
            entitiesOlderThanQuery(
                WowClassicEntities.id,
                Game.WOW_CLASSIC,
                olderThanMinutes,
                ::resultRowToEntity,
                maxEntities
            )
        }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        ioTransaction(db) {
            trackedEntitiesQuery(WowClassicEntities.id, WowClassicEntities.name, query, ::resultRowToEntity)
        }

    override suspend fun search(text: String, limit: Int): List<Entity> = ioTransaction(db) {
        searchQuery(
            WowClassicEntities.id,
            listOf(WowClassicEntities.name),
            WowClassicEntities.name.startsWith(text),
            limit,
            ::resultRowToEntity
        )
    }

    override suspend fun state(): List<WowEntity> = ioTransaction(db) {
        WowClassicEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun withState(initialState: List<WowEntity>): WowClassicEntityDatabaseRepository {
        ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(initialState) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowClassicEntities.batchInsert(initialState) {
                this[WowClassicEntities.id] = it.id
                this[WowClassicEntities.name] = it.name.lowercase()
                this[WowClassicEntities.region] = it.region
                this[WowClassicEntities.realm] = it.realm
                this[WowClassicEntities.blizzardId] = it.blizzardId
                this[WowClassicEntities.mode] = it.classicMode
            }
        }
        //This needs to be done to consume serial ids. Could be done in a different way but I don't dislike it.
        initialState.forEach { _ -> selectNextId(db) }
        return this
    }
}
