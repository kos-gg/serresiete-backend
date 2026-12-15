package com.kos.entities.groups.repository

import com.kos.common.InMemoryRepository
import com.kos.entities.domain.EntityRequest
import com.kos.entities.groups.Group
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.views.Game

class WowGuildsInMemoryRepository() :
    GroupsRepository,
    InMemoryRepository {
    private val guilds: MutableList<Triple<Group, String, Game>> = mutableListOf()

    override fun clear() {
        guilds.clear()
    }

    override suspend fun insert(group: Group, viewId: String, game: Game) {
        if (trackingViewId(group, game) == null) guilds.add(Triple(group.lowercased(), viewId, game))
    }

    private fun Group.lowercased(): Group = when (this) {
        is WowGuild -> copy(name = name.lowercase(), realm = realm.lowercase(), region = region.lowercase())
        is WowForeverGuild -> copy(name = name.lowercase(), region = region.lowercase())
    }

    override suspend fun getTracked(game: Game): List<Pair<Group, String>> =
        guilds.filter { it.third == game }.map { (guild, viewId, _) -> guild to viewId }

    override suspend fun findTracked(request: EntityRequest, game: Game): Pair<Group, String>? =
        request.trackedGuildKey()?.let { key ->
            guilds.firstOrNull {
                val guild = it.first.asBlizzardGuild()
                it.third == game &&
                        guild.name == key.name.lowercase() &&
                        guild.realmOrNull() == key.realm?.lowercase() &&
                        guild.region == key.region.lowercase() &&
                        guild.mode() == key.mode
            }?.let { it.first to it.second }
        }

    override suspend fun trackingViewId(group: Group, game: Game): String? =
        guilds.firstOrNull {
            it.first.externalId == group.externalId && it.third == game &&
                    it.first.asBlizzardGuild().mode() == group.asBlizzardGuild().mode()
        }?.second

    override suspend fun getGroup(viewId: String): Group? =
        guilds.firstOrNull { it.second == viewId }?.first

    override suspend fun state(): GroupsState {
        return GroupsState(guilds)
    }

    override suspend fun withState(initialState: GroupsState): GroupsRepository {
        guilds.addAll(initialState.groups)
        return this
    }
}
