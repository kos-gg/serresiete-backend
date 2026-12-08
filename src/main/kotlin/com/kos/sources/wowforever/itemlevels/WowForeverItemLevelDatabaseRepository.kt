package com.kos.sources.wowforever.itemlevels

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class WowForeverItemLevelDatabaseRepository(private val db: Database) : WowForeverItemLevelRepository {

    private object WowForeverItemLevelsTable : Table("wow_forever_item_levels") {
        val id = long("id")
        val level = integer("level")

        override val primaryKey = PrimaryKey(id)
    }

    override suspend fun getLevels(ids: Set<Long>): Map<Long, Int> =
        ioTransaction(db) {
            WowForeverItemLevelsTable.selectAll()
                .where { WowForeverItemLevelsTable.id inList ids }
                .associate { it[WowForeverItemLevelsTable.id] to it[WowForeverItemLevelsTable.level] }
        }

    override suspend fun insert(itemLevels: List<WowForeverItemLevel>) {
        ioTransaction(db) {
            WowForeverItemLevelsTable.batchInsert(itemLevels, ignore = true) {
                this[WowForeverItemLevelsTable.id] = it.id
                this[WowForeverItemLevelsTable.level] = it.level
            }
        }
    }

    override suspend fun state(): List<WowForeverItemLevel> =
        ioTransaction(db) {
            WowForeverItemLevelsTable.selectAll()
                .orderBy(WowForeverItemLevelsTable.id to SortOrder.ASC)
                .map { WowForeverItemLevel(it[WowForeverItemLevelsTable.id], it[WowForeverItemLevelsTable.level]) }
        }

    override suspend fun withState(initialState: List<WowForeverItemLevel>): WowForeverItemLevelRepository {
        insert(initialState)
        return this
    }
}
