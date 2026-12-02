package com.kos.sources.wow.staticdata.wowexpansion.repository

import com.kos.sources.wow.staticdata.wowexpansion.WowExpansion
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class WowExpansionDatabaseRepository(private val db: Database) : WowExpansionRepository {
    object WowExpansions : Table("wow_expansions") {
        val id = integer("id")
        val name = text("name")
        val isCurrentExpansion = bool("is_current_expansion")

        override val primaryKey = PrimaryKey(id, name)
    }

    override suspend fun getExpansions(): List<WowExpansion> {
        return ioTransaction(db) {
            WowExpansions.selectAll().map {
                resultRowToWowExpansion(it)
            }
        }
    }

    private fun resultRowToWowExpansion(it: ResultRow) = WowExpansion(
        it[WowExpansions.id],
        it[WowExpansions.name],
        it[WowExpansions.isCurrentExpansion],
    )

    override suspend fun state(): WowExpansionState {
        return ioTransaction(db) {
            WowExpansionState(
                WowExpansions.selectAll().map { resultRowToWowExpansion(it) }
            )
        }
    }

    override suspend fun withState(initialState: WowExpansionState): WowExpansionRepository {
        ioTransaction(db) {
            WowExpansions.batchInsert(initialState.wowExpansions) {
                this[WowExpansions.id] = it.id
                this[WowExpansions.name] = it.name
                this[WowExpansions.isCurrentExpansion] = it.isCurrentExpansion
            }
        }
        return this
    }
}