package com.kos.entities.groups.repository

import com.kos.common.WithState
import com.kos.entities.groups.Group
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.views.Game

interface WowGuildsRepository : WithState<WowGuildsState, WowGuildsRepository> {
    suspend fun insertGuild(guild: Group, viewId: String, game: Game)

    suspend fun getWowGuilds(game: Game): List<Pair<WowGuild, String>>

    suspend fun getForeverGuilds(): List<Pair<WowForeverGuild, String>>

    suspend fun findTrackedGuild(name: String, realm: String?, region: String, game: Game): Pair<Group, String>?
}

data class WowGuildsState(
    val guilds: List<Triple<Group, String, Game>>
)
