package com.kos.datacache.repository

import com.kos.common.getOrThrow
import com.kos.datacache.DataCache
import com.kos.views.Game
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.notInList
import com.kos.common.ioTransaction
import java.time.OffsetDateTime

class DataCacheDatabaseRepository(private val db: Database) : DataCacheRepository {

    override suspend fun withState(initialState: List<DataCache>): DataCacheDatabaseRepository {
        ioTransaction(db) {
            DataCaches.batchInsert(initialState) {
                this[DataCaches.entityId] = it.entityId
                this[DataCaches.data] = it.data
                this[DataCaches.inserted] = it.inserted.toString()
                this[DataCaches.game] = it.game.toString()
            }
        }
        return this
    }

    object DataCaches : Table("data_cache") {
        val entityId = long("entity_id")
        val data = text("data")
        val inserted = text("inserted")
        val game = text("game")

        override val primaryKey = PrimaryKey(entityId)
    }

    private fun resultRowToDataCache(row: ResultRow) = DataCache(
        row[DataCaches.entityId],
        row[DataCaches.data],
        OffsetDateTime.parse(row[DataCaches.inserted]),
        Game.fromString(row[DataCaches.game]).getOrThrow()
    )

    override suspend fun insert(data: List<DataCache>): Boolean {
        ioTransaction(db) {
            DataCaches.batchInsert(data) {
                this[DataCaches.entityId] = it.entityId
                this[DataCaches.data] = it.data
                this[DataCaches.inserted] = it.inserted.toString()
                this[DataCaches.game] = it.game.toString()
            }
        }
        return true
    }

    override suspend fun get(entityId: Long): List<DataCache> =
        ioTransaction(db) {
            DataCaches.selectAll().where { DataCaches.entityId.eq(entityId) }.map { resultRowToDataCache(it) }
        }

    override suspend fun getLatest(entityId: Long, game: Game): DataCache? =
        ioTransaction(db) {
            DataCaches.selectAll()
                .where { DataCaches.game.eq(game.toString()) and DataCaches.entityId.eq(entityId) }
                .orderBy(DataCaches.inserted, SortOrder.DESC)
                .limit(1)
                .singleOrNull()
                ?.let { resultRowToDataCache(it) }
        }

    override suspend fun getLatest(entityIds: List<Long>, game: Game): List<DataCache> =
        ioTransaction(db) {
            DataCaches.selectAll()
                .where { DataCaches.game.eq(game.toString()) and DataCaches.entityId.inList(entityIds) }
                .withDistinctOn(DataCaches.entityId)
                .orderBy(DataCaches.entityId to SortOrder.ASC, DataCaches.inserted to SortOrder.DESC)
                .map { resultRowToDataCache(it) }
        }

    override suspend fun deleteExpiredRecord(ttl: Long, game: Game?, keepLastRecord: Boolean): Int {
        val gameCondition = game?.let { DataCaches.game eq it.toString() }
        val expiredCondition = DataCaches.inserted.less(OffsetDateTime.now().minusHours(ttl).toString())

        val where =
            Op.TRUE
                .andIfNotNull(gameCondition)
                .and(expiredCondition)

        return if (keepLastRecord) ioTransaction(db) {
            val idsToRetain = DataCaches.select(DataCaches.entityId)
                .where(where)
                .groupBy(DataCaches.entityId)
                .having { DataCaches.entityId.count() eq 1 }
                .map { it[DataCaches.entityId] }

            DataCaches.deleteWhere {
                where.and(entityId notInList idsToRetain)
            }

        } else {
            ioTransaction(db) {
                DataCaches.deleteWhere { where }
            }
        }
    }

    override suspend fun clearRecords(game: Game?): Int {
        return ioTransaction(db) {
            val gameCondition = game?.let { DataCaches.game eq it.toString() }

            val where = Op.TRUE.andIfNotNull(gameCondition)

            DataCaches.deleteWhere { where }
        }
    }

    override suspend fun deleteByEntity(entityId: Long, game: Game): Int =
        ioTransaction(db) {
            DataCaches.deleteWhere { (DataCaches.entityId eq entityId) and (DataCaches.game eq game.toString()) }
        }

    override suspend fun state(): List<DataCache> =
        ioTransaction(db) { DataCaches.selectAll().map { resultRowToDataCache(it) } }
}