package com.kos.datacache.repository

import com.kos.common.getOrThrow
import com.kos.datacache.DataCache
import com.kos.views.Game
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.SqlExpressionBuilder.notInList
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import java.time.OffsetDateTime

class DataCacheDatabaseRepository(private val db: Database) : DataCacheRepository {

    override suspend fun withState(initialState: List<DataCache>): DataCacheDatabaseRepository {
        newSuspendedTransaction(Dispatchers.IO, db) {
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
        newSuspendedTransaction(Dispatchers.IO, db) {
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
        newSuspendedTransaction(Dispatchers.IO, db) {
            DataCaches.selectAll().where { DataCaches.entityId.eq(entityId) }.map { resultRowToDataCache(it) }
        }

    override suspend fun getLatest(entityId: Long, game: Game): DataCache? =
        newSuspendedTransaction(Dispatchers.IO, db) {
            DataCaches.selectAll()
                .where { DataCaches.game.eq(game.toString()) and DataCaches.entityId.eq(entityId) }
                .orderBy(DataCaches.inserted, SortOrder.DESC)
                .limit(1)
                .singleOrNull()
                ?.let { resultRowToDataCache(it) }
        }

    override suspend fun deleteExpiredRecord(ttl: Long, game: Game?, keepLastRecord: Boolean): Int {
        val gameCondition = game?.let { DataCaches.game eq it.toString() }
        val expiredCondition = DataCaches.inserted.less(OffsetDateTime.now().minusHours(ttl).toString())

        val where =
            Op.TRUE
                .andIfNotNull(gameCondition)
                .and(expiredCondition)

        return if (keepLastRecord) newSuspendedTransaction(Dispatchers.IO, db) {
            val idsToRetain = DataCaches.select(DataCaches.entityId)
                .where(where)
                .groupBy(DataCaches.entityId)
                .having { DataCaches.entityId.count() eq 1 }
                .map { it[DataCaches.entityId] }

            DataCaches.deleteWhere {
                where.and(entityId notInList idsToRetain)
            }

        } else {
            newSuspendedTransaction(Dispatchers.IO, db) {
                DataCaches.deleteWhere { where }
            }
        }
    }

    override suspend fun clearRecords(game: Game?): Int {
        return newSuspendedTransaction(Dispatchers.IO, db) {
            val gameCondition = game?.let { DataCaches.game eq it.toString() }

            val where = Op.TRUE.andIfNotNull(gameCondition)

            DataCaches.deleteWhere { where }
        }
    }

    override suspend fun deleteByEntity(entityId: Long, game: Game): Int =
        newSuspendedTransaction(Dispatchers.IO, db) {
            DataCaches.deleteWhere { (DataCaches.entityId eq entityId) and (DataCaches.game eq game.toString()) }
        }

    override suspend fun state(): List<DataCache> =
        newSuspendedTransaction(Dispatchers.IO, db) { DataCaches.selectAll().map { resultRowToDataCache(it) } }
}