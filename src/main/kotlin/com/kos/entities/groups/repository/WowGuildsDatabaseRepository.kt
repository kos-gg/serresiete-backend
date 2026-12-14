package com.kos.entities.groups.repository

import com.kos.common.getOrThrow
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.groups.Group
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.views.Game
import com.kos.views.repository.ViewsDatabaseRepository
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class WowGuildsDatabaseRepository(private val db: Database) : GroupsRepository {

    object WowGuilds : Table("wow_guilds") {
        val blizzardId = long("blizzard_id")
        val name = text("name")
        val realm = text("realm").nullable()
        val region = text("region")
        val viewId = text("view_id").references(ViewsDatabaseRepository.Views.id, ReferenceOption.CASCADE)
        val game = text("game")
        val mode = text("mode")

        override val primaryKey = PrimaryKey(blizzardId, game, mode)
    }

    private fun rowToGuild(row: ResultRow): Pair<Group, String> =
        (rowToWowGuild(row) ?: rowToForeverGuild(row)) to row[WowGuilds.viewId]

    private fun rowToWowGuild(row: ResultRow): WowGuild? =
        row[WowGuilds.realm]?.let { realm ->
            WowGuild(
                row[WowGuilds.name],
                realm,
                row[WowGuilds.region],
                row[WowGuilds.blizzardId],
                WowClassicMode.valueOf(row[WowGuilds.mode])
            )
        }

    private fun rowToForeverGuild(row: ResultRow): WowForeverGuild =
        WowForeverGuild(row[WowGuilds.name], row[WowGuilds.region], row[WowGuilds.blizzardId])

    override suspend fun insert(group: Group, viewId: String, game: Game) {
        val guild = group.asBlizzardGuild()
        ioTransaction(db) {
            WowGuilds.insertIgnore {
                it[WowGuilds.blizzardId] = guild.blizzardId
                it[WowGuilds.name] = guild.name.lowercase()
                it[WowGuilds.realm] = guild.realmOrNull()?.lowercase()
                it[WowGuilds.region] = guild.region.lowercase()
                it[WowGuilds.viewId] = viewId
                it[WowGuilds.game] = game.toString()
                it[WowGuilds.mode] = guild.mode().name
            }
        }
    }

    override suspend fun getTracked(game: Game): List<Pair<Group, String>> =
        ioTransaction(db) {
            WowGuilds.selectAll().where { WowGuilds.game.eq(game.toString()) }.map { rowToGuild(it) }
        }

    override suspend fun findTracked(request: EntityRequest, game: Game): Pair<Group, String>? =
        request.trackedGuildKey()?.let { findTrackedGuild(it, game) }

    override suspend fun trackingViewId(group: Group, game: Game): String? =
        ioTransaction(db) {
            val guild = group.asBlizzardGuild()
            WowGuilds.select(WowGuilds.viewId)
                .where {
                    WowGuilds.blizzardId.eq(guild.blizzardId)
                        .and(WowGuilds.game.eq(game.toString()))
                        .and(WowGuilds.mode.eq(guild.mode().name))
                }
                .map { it[WowGuilds.viewId] }
                .singleOrNull()
        }

    override suspend fun getGroup(viewId: String): Group? =
        ioTransaction(db) {
            WowGuilds.selectAll().where { WowGuilds.viewId.eq(viewId) }.map { rowToGuild(it).first }.firstOrNull()
        }

    private suspend fun findTrackedGuild(key: TrackedGuildKey, game: Game): Pair<Group, String>? {
        return ioTransaction(db) {
            WowGuilds.selectAll()
                .where {
                    WowGuilds.game.eq(game.toString())
                        .and(WowGuilds.name.eq(key.name.lowercase()))
                        .and(WowGuilds.realm.eq(key.realm?.lowercase()))
                        .and(WowGuilds.region.eq(key.region.lowercase()))
                        .and(WowGuilds.mode.eq(key.mode.name))
                }
                .limit(1)
                .map { rowToGuild(it) }
                .singleOrNull()
        }
    }

    override suspend fun state(): GroupsState {
        return ioTransaction(db) {
            GroupsState(
                WowGuilds.selectAll().map {
                    val (guild, viewId) = rowToGuild(it)
                    Triple(guild, viewId, Game.fromString(it[WowGuilds.game]).getOrThrow())
                }
            )
        }
    }

    override suspend fun withState(initialState: GroupsState): GroupsRepository {
        ioTransaction(db) {
            WowGuilds.batchInsert(initialState.groups) {
                val guild = it.first.asBlizzardGuild()
                this[WowGuilds.blizzardId] = guild.blizzardId
                this[WowGuilds.name] = guild.name.lowercase()
                this[WowGuilds.realm] = guild.realmOrNull()?.lowercase()
                this[WowGuilds.region] = guild.region.lowercase()
                this[WowGuilds.viewId] = it.second
                this[WowGuilds.game] = it.third.toString()
                this[WowGuilds.mode] = guild.mode().name
            }
        }

        return this
    }
}
