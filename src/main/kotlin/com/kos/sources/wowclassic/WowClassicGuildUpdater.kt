package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntityUpdater
import com.kos.entities.GroupUpdateFailed
import com.kos.entities.PartialFailure
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupUpdater
import com.kos.entities.groups.WowGuild
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.classicMode
import com.kos.views.repository.ViewsRepository

class WowClassicGuildUpdater(
    guildResolver: WowClassicGuildResolver,
    entitiesRepository: EntitiesRepository,
    private val viewsRepository: ViewsRepository,
    dataCacheRepository: DataCacheRepository
) : EntityUpdater<Pair<Group, String>> {

    private val guildUpdater = GroupUpdater(guildResolver, entitiesRepository, viewsRepository)
    private val cachedData = WowClassicCachedData(dataCacheRepository)

    override suspend fun update(
        entities: List<Pair<Group, String>>
    ): List<PartialFailure> =
        entities.mapNotNull { (group, viewId) ->
            //TODO: Type GroupSource by its group (GroupSource<G : Group>) so this updater receives WowGuild without a cast
            val guild = group as WowGuild
            Either.catch { modeOf(viewId, guild) }.fold(
                ifLeft = { GroupUpdateFailed(guild, it) },
                ifRight = { mode ->
                    val request = WowEntityRequest(guild.name, guild.region, guild.realm, mode = mode)
                    guildUpdater.update(guild, request, listOf(viewId), canLeaveView(mode))
                }
            )
        }

    private suspend fun modeOf(viewId: String, guild: WowGuild): WowClassicMode =
        checkNotNull(viewsRepository.get(viewId)?.extraArguments.classicMode) {
            "view $viewId of WoW Classic guild ${guild.name} has no mode"
        }

    private fun canLeaveView(mode: WowClassicMode): suspend (entityId: Long) -> Boolean =
        if (mode == WowClassicMode.ERA_HARDCORE) { entityId -> !cachedData.isDead(entityId) }
        else { _ -> true }
}
