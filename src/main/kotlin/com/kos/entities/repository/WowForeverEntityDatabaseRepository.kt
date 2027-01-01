package com.kos.entities.repository

import com.kos.common.WithState
import com.kos.entities.domain.*
import com.kos.views.Game
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import com.kos.common.ioTransaction

class WowForeverEntityDatabaseRepository(private val db: Database) :
    GameEntityRepository,
    WithState<List<WowForeverEntity>, WowForeverEntityDatabaseRepository> {

    private object WowForeverEntities : Table("wow_forever_entities") {
        val id = long("id").references(EntitiesDatabaseRepository.Entities.id, onDelete = ReferenceOption.CASCADE)
        val name = text("name")
        val surname = text("surname")
        val region = text("region")
        val blizzardId = long("blizzard_id")

        override val primaryKey = PrimaryKey(id)
    }

    private fun resultRowToEntity(row: ResultRow) = WowForeverEntity(
        row[WowForeverEntities.id],
        row[WowForeverEntities.name],
        row[WowForeverEntities.surname],
        row[WowForeverEntities.region],
        row[WowForeverEntities.blizzardId]
    )

    private fun byNameSurnameAndRegion(name: String, surname: String, region: String): Op<Boolean> =
        WowForeverEntities.name.eq(name.lowercase())
            .and(WowForeverEntities.surname.eq(surname.lowercase()))
            .and(WowForeverEntities.region.eq(region))

    private suspend fun insertRows(entities: List<WowForeverEntity>): List<Entity> =
        ioTransaction(db) {
            EntitiesDatabaseRepository.Entities.batchInsert(entities) {
                this[EntitiesDatabaseRepository.Entities.id] = it.id
            }
            WowForeverEntities.batchInsert(entities) {
                this[WowForeverEntities.id] = it.id
                this[WowForeverEntities.name] = it.name.lowercase()
                this[WowForeverEntities.surname] = it.surname.lowercase()
                this[WowForeverEntities.region] = it.region
                this[WowForeverEntities.blizzardId] = requireNotNull(it.blizzardId) { "missing blizzardId for $it" }
            }.map { resultRowToEntity(it) }
        }

    override suspend fun insert(entities: List<InsertEntityRequest>): List<Entity> =
        insertRows(entities.map { request ->
            require(request is WowForeverEntityRequest) { "problem inserting $request for WOW_FOREVER" }
            request.toEntity(selectNextId(db))
        })

    override suspend fun update(id: Long, entity: InsertEntityRequest): Int =
        ioTransaction(db) {
            when (entity) {
                is WowForeverEntityRequest -> WowForeverEntities.update({ WowForeverEntities.id eq id }) {
                    it[name] = entity.name.lowercase()
                    it[surname] = entity.surname.lowercase()
                    it[region] = entity.region
                    entity.blizzardId?.let { blizzardIdValue -> it[blizzardId] = blizzardIdValue }
                }

                else -> throw IllegalArgumentException("problem updating $id: $entity for WOW_FOREVER")
            }
        }

    override suspend fun get(id: Long): Entity? = ioTransaction(db) {
        WowForeverEntities.selectAll().where { WowForeverEntities.id.eq(id) }.singleOrNull()
            ?.let { resultRowToEntity(it) }
    }

    override suspend fun get(request: EntityRequest): Entity? = ioTransaction(db) {
        request as WowForeverEntityRequest
        WowForeverEntities.selectAll()
            .where { byNameSurnameAndRegion(request.name, request.surname, request.region) }
            .map { resultRowToEntity(it) }
            .singleOrNull()
    }

    override suspend fun get(entity: InsertEntityRequest): Entity? = ioTransaction(db) {
        entity as WowForeverEntityRequest
        WowForeverEntities.selectAll()
            .where {
                entity.blizzardId?.let { WowForeverEntities.blizzardId.eq(it).and(WowForeverEntities.region.eq(entity.region)) }
                    ?: byNameSurnameAndRegion(entity.name, entity.surname, entity.region)
            }
            .map { resultRowToEntity(it) }
            .singleOrNull()
    }

    override suspend fun getAll(): List<Entity> = state()

    override suspend fun getOlderThan(olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        ioTransaction(db) {
            entitiesOlderThanQuery(
                WowForeverEntities.id,
                Game.WOW_FOREVER,
                olderThanMinutes,
                ::resultRowToEntity,
                maxEntities
            )
        }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        ioTransaction(db) {
            trackedEntitiesQuery(WowForeverEntities.id, WowForeverEntities.name, query, ::resultRowToEntity)
        }

    suspend fun search(namePrefix: String, surnamePrefix: String, limit: Int): List<WowForeverEntity> =
        ioTransaction(db) {
            WowForeverEntities.selectAll()
                .where {
                    WowForeverEntities.name.startsWith(namePrefix)
                        .and(WowForeverEntities.surname.startsWith(surnamePrefix))
                }
                .orderBy(
                    WowForeverEntities.name.charLength() to SortOrder.ASC,
                    WowForeverEntities.name to SortOrder.ASC,
                    WowForeverEntities.surname.charLength() to SortOrder.ASC,
                    WowForeverEntities.surname to SortOrder.ASC,
                    WowForeverEntities.id to SortOrder.ASC
                )
                .limit(limit)
                .map { resultRowToEntity(it) }
        }

    override suspend fun state(): List<WowForeverEntity> = ioTransaction(db) {
        WowForeverEntities.selectAll().map { resultRowToEntity(it) }
    }

    override suspend fun withState(initialState: List<WowForeverEntity>): WowForeverEntityDatabaseRepository {
        insertRows(initialState)
        initialState.forEach { _ -> selectNextId(db) }
        return this
    }
}
