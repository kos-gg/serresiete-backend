package com.kos.sources.wow

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import arrow.core.raise.recover
import arrow.fx.coroutines.parMapUnordered
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.common.WithLogger
import com.kos.common.split
import com.kos.entities.domain.*
import com.kos.entities.groups.GroupExistenceChecker
import com.kos.entities.groups.GroupResolver
import com.kos.entities.groups.GroupWithMembers
import com.kos.entities.groups.WowGuild
import com.kos.entities.repository.EntitiesRepository
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonRepository
import com.kos.views.Game
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class WowGuildResolver(
    override val entitiesRepository: EntitiesRepository,
    private val blizzardClient: BlizzardClient,
    private val wowSeasonRepository: WowSeasonRepository
) : GroupResolver<WowGuild, WowEntityRequest>, GroupExistenceChecker, WithLogger("WowGuildResolver") {
    companion object {
        private const val MAX_CHARACTER_LEVEL = 90
        private const val SCORE_CUTOFF = 1000
    }

    override val game = Game.WOW

    override suspend fun resolveGroup(group: EntityRequest): GroupWithMembers<WowGuild, WowEntityRequest> {
        val guildRequest = group as WowEntityRequest
        logger.info("Resolving guild ${guildRequest.name} (${guildRequest.region}/${guildRequest.realm})")

        val roster =
            blizzardClient
                .getRetailGuildRoster(guildRequest.region, guildRequest.realm, guildRequest.name)
                .getOrElse {
                    if (it is NotFound) throw ExpectedFailure("Guild ${guildRequest.name} (${guildRequest.region}/${guildRequest.realm}) not found")
                    else error("Third party call failed: $it")
                }

        val wowEntityRequests = roster.members
            .filter { it.level >= MAX_CHARACTER_LEVEL }
            .map {
                WowEntityRequest(
                    it.name.lowercase(),
                    guildRequest.region,
                    it.realmSlug ?: guildRequest.realm,
                    it.id
                )
            }

        return GroupWithMembers(payload(roster.guildId, guildRequest), wowEntityRequests)
    }

    override suspend fun resolveRoster(newMembers: List<WowEntityRequest>): List<InsertEntityRequest> {
        val seasonId = checkNotNull(wowSeasonRepository.getCurrentSeason()?.id) { "There is no current mythic+ season" }

        val (failed, scored) = newMembers.asFlow()
            .parMapUnordered(10) { req -> scoreOf(req, seasonId) }
            .toList()
            .split()

        val (competitive, belowScore) = scored.partition { (_, score) -> score >= SCORE_CUTOFF }

        logger.info(
            "Resolved ${newMembers.size} new guild members: ${competitive.size} kept, " +
                    "${belowScore.size} below minimum mythic+ score, ${failed.size} failed"
        )

        return competitive.map { (req, _) -> req }
    }

    override fun hasMemberChanged(member: WowEntityRequest, tracked: Entity): Boolean =
        (tracked as WowEntity).let { member.name != it.name || member.realm != it.realm }

    override suspend fun exists(group: EntityRequest): Either<ClientError, WowGuild> =
        (group as WowEntityRequest).let { guild ->
            blizzardClient.getRetailGuildRoster(guild.region, guild.realm, guild.name).map { payload(it.guildId, guild) }
        }

    private suspend fun scoreOf(
        req: WowEntityRequest,
        seasonId: Int
    ): Either<ClientError, Pair<WowEntityRequest, Double>> =
        either {
            recover({
                req to blizzardClient.getMythicKeystoneProfile(req.region, req.realm, req.name, seasonId).bind().rating
            }) {
                if (it is NotFound) req to 0.0 else raise(it)
            }
        }

    private fun payload(guildId: Long, guild: WowEntityRequest): WowGuild =
        WowGuild(
            guild.name.lowercase(),
            guild.realm.lowercase(),
            guild.region.lowercase(),
            guildId
        )

}
