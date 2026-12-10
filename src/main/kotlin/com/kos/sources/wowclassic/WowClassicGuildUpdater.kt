package com.kos.sources.wowclassic

import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntityUpdater
import com.kos.entities.PartialFailure
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupUpdater
import com.kos.entities.groups.WowGuild
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.repository.ViewsRepository

class WowClassicGuildUpdater(
    guildResolver: WowClassicGuildResolver,
    entitiesRepository: EntitiesRepository,
    viewsRepository: ViewsRepository,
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
            guildUpdater.update(guild, guild.toRequest(), listOf(viewId), canLeaveView(guild.mode))
        }

    private fun canLeaveView(mode: WowClassicMode): suspend (entityId: Long) -> Boolean =
        if (mode == WowClassicMode.ERA_HARDCORE) { entityId -> !cachedData.isDead(entityId) }
        else { _ -> true }
}
