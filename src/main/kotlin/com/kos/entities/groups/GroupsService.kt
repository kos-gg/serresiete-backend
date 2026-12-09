package com.kos.entities.groups

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.recover
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.common.WithLogger
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.entities.EntityUpdater
import com.kos.entities.PartialFailure
import com.kos.entities.domain.EntityRequest
import com.kos.entities.groups.repository.GroupsRepository
import com.kos.views.Game

interface GroupExistenceChecker {
    suspend fun exists(group: EntityRequest): Either<ClientError, Group>
}

class GroupSource(
    val resolver: GroupResolver<*, *>,
    val updater: EntityUpdater<Pair<Group, String>>,
    val existenceChecker: GroupExistenceChecker? = null
)

class GroupsService(
    private val groupsRepository: GroupsRepository,
    private val sources: Map<Game, GroupSource>
) : WithLogger("GroupsService") {

    suspend fun exists(request: EntityRequest, game: Game): Either<ThirdPartyUnavailable, GuildExistsResponse> =
        findTracked(request, game)
            ?.let { (group, viewId) -> Either.Right(GuildExistsResponse(group, viewId)) }
            ?: either {
                val existenceChecker = checkNotNull(sourceFor(game).existenceChecker) { "$game groups can't be checked" }
                recover({
                    GuildExistsResponse(existenceChecker.exists(request).bind(), null)
                }) {
                    if (it is NotFound) GuildExistsResponse(null, null)
                    else {
                        logger.warn("Couldn't check whether $game group $request exists: $it")
                        raise(ThirdPartyUnavailable)
                    }
                }
            }

    suspend fun resolve(request: EntityRequest, game: Game): ResolvedGroup<*, *> =
        sourceFor(game).resolver.resolve(request)

    suspend fun update(game: Game): List<PartialFailure> =
        sourceFor(game).updater.update(groupsRepository.getTracked(game))

    suspend fun insert(group: Group, viewId: String, game: Game) = groupsRepository.insert(group, viewId, game)

    suspend fun findTracked(request: EntityRequest, game: Game): Pair<Group, String>? =
        groupsRepository.findTracked(request, game)

    suspend fun trackingViewId(group: Group, game: Game): String? = groupsRepository.trackingViewId(group, game)

    private fun sourceFor(game: Game): GroupSource = checkNotNull(sources[game]) { "$game has no groups" }
}
