package com.kos.sources.wowforever

import arrow.core.Either
import arrow.core.getOrElse
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.common.WithLogger
import com.kos.entities.domain.*
import com.kos.entities.groups.GroupExistenceChecker
import com.kos.entities.groups.GroupResolver
import com.kos.entities.groups.GroupWithMembers
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.repository.EntitiesRepository
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.views.Game

class WowForeverGuildResolver(
    override val entitiesRepository: EntitiesRepository,
    private val blizzardClient: BlizzardClient
) : GroupResolver<WowForeverGuild, WowForeverEntityRequest>, GroupExistenceChecker, WithLogger("WowForeverGuildResolver") {
    companion object {
        private const val MIN_MEMBER_LEVEL = 10
    }

    override val game = Game.WOW_FOREVER

    override suspend fun resolveGroup(group: EntityRequest): GroupWithMembers<WowForeverGuild, WowForeverEntityRequest> {
        val guildRequest = group as WowForeverEntityRequest
        logger.info("Resolving guild ${guildRequest.name} (${guildRequest.region})")

        val roster =
            blizzardClient
                .getForeverGuildRoster(guildRequest.region, guildRequest.name)
                .getOrElse {
                    if (it is NotFound) throw ExpectedFailure("Guild ${guildRequest.name} (${guildRequest.region}) not found")
                    else error("Third party call failed: $it")
                }

        val wowForeverEntityRequests = roster.members
            .filter { it.level >= MIN_MEMBER_LEVEL }
            .map {
                WowForeverEntityRequest(
                    it.name.lowercase(),
                    it.surname.lowercase(),
                    guildRequest.region,
                    it.id
                )
            }

        return GroupWithMembers(payload(roster.guildId, guildRequest), wowForeverEntityRequests)
    }

    override suspend fun resolveRoster(newMembers: List<WowForeverEntityRequest>): List<InsertEntityRequest> =
        newMembers

    override fun hasMemberChanged(member: WowForeverEntityRequest, tracked: Entity): Boolean =
        (tracked as WowForeverEntity).let { member.name != it.name || member.surname != it.surname }

    override suspend fun exists(group: EntityRequest): Either<ClientError, WowForeverGuild> =
        (group as WowForeverEntityRequest).let { guild ->
            blizzardClient.getForeverGuildRoster(guild.region, guild.name).map { payload(it.guildId, guild) }
        }

    private fun payload(guildId: Long, guild: WowForeverEntityRequest): WowForeverGuild =
        WowForeverGuild(
            guild.name.lowercase(),
            guild.region.lowercase(),
            guildId
        )
}
