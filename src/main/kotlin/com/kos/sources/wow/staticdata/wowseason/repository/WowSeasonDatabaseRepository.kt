package com.kos.sources.wow.staticdata.wowseason.repository

import com.kos.sources.wow.staticdata.wowseason.WowSeason
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class WowSeasonDatabaseRepository(private val db: Database) : WowSeasonRepository {
    object WowSeasons : Table("mythic_plus_seasons") {
        val seasonId = integer("id")
        val name = text("name")
        val slug = text("slug")
        val expansionId = integer("expansion_id")
        val data = text("data")
        val isCurrentSeason = bool("is_current_season")

        override val primaryKey = PrimaryKey(seasonId, expansionId)
    }

    override suspend fun insert(season: WowSeason): Boolean =
        ioTransaction(db) {
            val inserted = WowSeasons.insertIgnore {
                it[seasonId] = season.id
                it[name] = season.name
                it[slug] = season.slug
                it[expansionId] = season.expansionId
                it[data] = season.seasonData
                it[isCurrentSeason] = season.isCurrentSeason
            }.insertedCount == 1

            if (inserted && season.isCurrentSeason) WowSeasons.update({
                (WowSeasons.isCurrentSeason eq true) and
                        ((WowSeasons.seasonId neq season.id) or (WowSeasons.expansionId neq season.expansionId))
            }) { it[isCurrentSeason] = false }

            inserted
        }

    override suspend fun getCurrentSeason(): WowSeason? {
        return ioTransaction(db) {
            WowSeasons.selectAll().where { WowSeasons.isCurrentSeason eq true }.map { resultRowToWowSeason(it) }
                .firstOrNull()
        }
    }

    override suspend fun state(): WowSeasonsState {
        return ioTransaction(db) {
            WowSeasonsState(
                WowSeasons.selectAll().orderBy(WowSeasons.expansionId to SortOrder.ASC, WowSeasons.seasonId to SortOrder.ASC)
                    .map { resultRowToWowSeason(it) }
            )
        }
    }

    override suspend fun withState(initialState: WowSeasonsState): WowSeasonRepository {
        ioTransaction(db) {
            WowSeasons.batchInsert(initialState.wowSeasons) {
                this[WowSeasons.seasonId] = it.id
                this[WowSeasons.name] = it.name
                this[WowSeasons.slug] = it.slug
                this[WowSeasons.expansionId] = it.expansionId
                this[WowSeasons.data] = it.seasonData
                this[WowSeasons.isCurrentSeason] = it.isCurrentSeason
            }
        }

        return this
    }

    private fun resultRowToWowSeason(row: ResultRow) = WowSeason(
        row[WowSeasons.seasonId],
        row[WowSeasons.name],
        row[WowSeasons.slug],
        row[WowSeasons.expansionId],
        row[WowSeasons.data],
        row[WowSeasons.isCurrentSeason]
    )
}