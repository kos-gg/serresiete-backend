package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction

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
            WowEntity(
                selectNextId(db),
                request.name.lowercase(),
                request.region,
                request.realm,
                request.blizzardId ?: 0,
                request.classicMode
            )
        }
        return newSuspendedTransaction(Dispatchers.IO, db) {
            EntitiesDatabaseRepository.Entities.batchInsert(charsToInsert) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowClassicEntities.batchInsert(charsToInsert) {
                this[WowClassicEntities.id] = it.id
                this[WowClassicEntities.name] = it.name
                this[WowClassicEntities.region] = it.region
                this[WowClassicEntities.realm] = it.realm
                this[WowClassicEntities.blizzardId] = it.blizzardId ?: 0
                this[WowClassicEntities.mode] = it.classicMode
            }.map { resultRowToEntity(it) }
        }
    }

    override suspend fun update(id: Long, entity: InsertEntityRequest): Int =
        newSuspendedTransaction(Dispatchers.IO, db) {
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

    override suspend fun get(id: Long): Entity? = newSuspendedTransaction(Dispatchers.IO, db) {
        WowClassicEntities.selectAll().where { WowClassicEntities.id.eq(id) }.singleOrNull()
            ?.let { resultRowToEntity(it) }
    }

    override suspend fun get(request: EntityRequest): Entity? = newSuspendedTransaction(Dispatchers.IO, db) {
        request as WowEntityRequest
        WowClassicEntities.selectAll().where { sameCharacter(request) }
            .orderBy(WowClassicEntities.id, SortOrder.DESC)
            .limit(1)
            .map { resultRowToEntity(it) }
            .singleOrNull()
    }

    override suspend fun get(entity: InsertEntityRequest): Entity? = newSuspendedTransaction(Dispatchers.IO, db) {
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

    override suspend fun getAll(): List<Entity> = newSuspendedTransaction(Dispatchers.IO, db) {
        WowClassicEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun getOlderThan(olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        newSuspendedTransaction(Dispatchers.IO, db) {
            entitiesOlderThanQuery(
                WowClassicEntities.id,
                Game.WOW_CLASSIC,
                olderThanMinutes,
                ::resultRowToEntity,
                maxEntities
            )
        }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        newSuspendedTransaction(Dispatchers.IO, db) {
            trackedEntitiesQuery(WowClassicEntities.id, WowClassicEntities.name, query, ::resultRowToEntity)
        }

    override suspend fun state(): List<WowEntity> = newSuspendedTransaction(Dispatchers.IO, db) {
        WowClassicEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun withState(initialState: List<WowEntity>): WowClassicEntityDatabaseRepository {
        newSuspendedTransaction(Dispatchers.IO, db) {
            EntitiesDatabaseRepository.Entities.batchInsert(initialState) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowClassicEntities.batchInsert(initialState) {
                this[WowClassicEntities.id] = it.id
                this[WowClassicEntities.name] = it.name.lowercase()
                this[WowClassicEntities.region] = it.region
                this[WowClassicEntities.realm] = it.realm
                //TODO: at some point this should stop being nullable
                this[WowClassicEntities.blizzardId] = it.blizzardId ?: -1
                this[WowClassicEntities.mode] = it.classicMode
            }
        }
        //This needs to be done to consume serial ids. Could be done in a different way but I don't dislike it.
        initialState.forEach { _ -> selectNextId(db) }
        return this
    }
}
