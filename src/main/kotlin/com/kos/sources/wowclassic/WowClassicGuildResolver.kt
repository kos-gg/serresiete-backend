package com.kos.sources.wowclassic

import arrow.core.getOrElse
import com.kos.entities.guilds.WowGuild
import com.kos.entities.guilds.GuildWithRoster
import com.kos.entities.guilds.GuildResolver
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.NotFound
import com.kos.entities.domain.Entity
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.GuildRoster
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.classicMode
import com.kos.entities.repository.EntitiesRepository
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.views.Game

class WowClassicGuildResolver(
    override val entitiesRepository: EntitiesRepository,
    private val blizzardClient: BlizzardClient,
    private val characterResolver: WowClassicEntityResolver
) : GuildResolver<WowGuild, WowEntityRequest> {
    companion object {
        private const val MIN_MEMBER_LEVEL = 10
    }

    override val game = Game.WOW_CLASSIC

    override suspend fun resolveGuild(guild: EntityRequest): GuildWithRoster<WowGuild, WowEntityRequest> {
        val guildReq = guild as WowEntityRequest
        val (guildRoster, members) = resolveRoster(guildReq.classicMode, guildReq.region, guildReq.realm, guildReq.name)
        return GuildWithRoster(payload(guildRoster, guildReq), members)
    }

    override suspend fun resolveRoster(newMembers: List<WowEntityRequest>): List<InsertEntityRequest> =
        characterResolver.resolve(newMembers).entities.map { (request, _) -> request }

    override fun hasGuildMemberChanged(member: WowEntityRequest, tracked: Entity): Boolean =
        (tracked as WowEntity).let { member.name != it.name || member.realm != it.realm }

    private fun payload(guildRoster: GuildRoster, guild: WowEntityRequest): WowGuild =
        WowGuild(
            name = guild.name,
            realm = guild.realm,
            region = guild.region,
            blizzardId = guildRoster.guildId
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
