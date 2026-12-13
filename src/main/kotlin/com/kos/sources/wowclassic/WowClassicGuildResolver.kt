package com.kos.sources.wowclassic

import arrow.core.Either
import arrow.core.getOrElse
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.entities.domain.*
import com.kos.entities.groups.GroupResolver
import com.kos.entities.groups.GroupWithMembers
import com.kos.entities.groups.WowGuild
import com.kos.entities.repository.EntitiesRepository
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.views.Game

class WowClassicGuildResolver(
    override val entitiesRepository: EntitiesRepository,
    private val blizzardClient: BlizzardClient,
    private val wowClassicEntityResolver: WowClassicEntityResolver
) : GroupResolver<WowGuild, WowEntityRequest> {
    companion object {
        private const val MIN_MEMBER_LEVEL = 10
    }

    override val game = Game.WOW_CLASSIC

    override suspend fun resolveGroup(group: EntityRequest): GroupWithMembers<WowGuild, WowEntityRequest> {
        val guildReq = group as WowEntityRequest
        val (guildRoster, members) = resolveRoster(guildReq.classicMode, guildReq.region, guildReq.realm, guildReq.name)
        return GroupWithMembers(payload(guildRoster, guildReq), members)
    }

    override suspend fun resolveRoster(newMembers: List<WowEntityRequest>): List<InsertEntityRequest> =
        wowClassicEntityResolver.resolve(newMembers).entities.map { (request, _) -> request }

    override fun hasMemberChanged(member: WowEntityRequest, tracked: Entity): Boolean =
        (tracked as WowEntity).let { member.name != it.name || member.realm != it.realm }

    override suspend fun exists(group: EntityRequest): Either<ClientError, WowGuild> =
        (group as WowEntityRequest).let { guild ->
            blizzardClient.getClassicGuildRoster(guild.classicMode, guild.region, guild.realm, guild.name)
                .map { payload(it, guild) }
        }

    private fun payload(guildRoster: GuildRoster, guild: WowEntityRequest): WowGuild =
        WowGuild(
            name = guild.name,
            realm = guild.realm,
            region = guild.region,
            blizzardId = guildRoster.guildId,
            mode = guild.classicMode
        )

    suspend fun resolveRoster(
        mode: WowClassicMode,
        region: String,
        realm: String,
        name: String
    ): Pair<GuildRoster, List<WowEntityRequest>> {
        val roster = blizzardClient
            .getClassicGuildRoster(mode, region, realm, name)
            .getOrElse {
                if (it is NotFound) throw ExpectedFailure("Guild $name ($region/$realm) not found")
                else error("Third party call failed: $it")
            }

        val memberReqs = roster.members
            .asSequence()
            .filter { it.level >= MIN_MEMBER_LEVEL }
            .map { WowEntityRequest(it.name.lowercase(), region, it.realmSlug ?: realm, it.id, mode = mode) }
            .toList()

        return Pair(roster, memberReqs)
    }
}
