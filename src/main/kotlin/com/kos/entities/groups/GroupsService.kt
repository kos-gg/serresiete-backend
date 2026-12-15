package com.kos.entities.groups

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.recover
import com.kos.clients.NotFound
import com.kos.common.WithLogger
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.entities.EntityUpdater
import com.kos.entities.PartialFailure
import com.kos.entities.domain.EntityRequest
import com.kos.entities.groups.repository.GroupsRepository
import com.kos.views.Game

class GroupSource(
    val resolver: GroupResolver<*, *>,
    val updater: EntityUpdater<Pair<Group, String>>
)

class GroupsService(
    private val groupsRepository: GroupsRepository,
    private val sources: Map<Game, GroupSource>
) : WithLogger("GroupsService") {

    suspend fun exists(request: EntityRequest, game: Game): Either<ThirdPartyUnavailable, GroupLookup> =
        either<ThirdPartyUnavailable, GroupLookup> {
            val trackedGroup = findTracked(request, game)

            trackedGroup?.let { (group, viewId) -> GroupLookup.Tracked(group, viewId) }
                ?: recover({
                    val checkedGroup = groupSource(game).resolver.exists(request).bind()
                    GroupLookup.Untracked(checkedGroup)
                }) { error ->
                    when (error) {
                        is NotFound -> GroupLookup.Missing
                        else -> {
                            logger.warn("Couldn't check whether $game group $request exists: $error")
                            raise(ThirdPartyUnavailable)
                        }
                    }
                }
        }

    suspend fun resolve(request: EntityRequest, game: Game): ResolvedGroup<*, *> =
        groupSource(game).resolver.resolve(request)

    suspend fun update(game: Game): List<PartialFailure> =
        groupSource(game).updater.update(groupsRepository.getTracked(game))

    suspend fun insert(group: Group, viewId: String, game: Game) = groupsRepository.insert(group, viewId, game)

    suspend fun findTracked(request: EntityRequest, game: Game): Pair<Group, String>? =
        groupsRepository.findTracked(request, game)

    suspend fun trackingViewId(group: Group, game: Game): String? = groupsRepository.trackingViewId(group, game)

    suspend fun getGroup(viewId: String): Group? = groupsRepository.getGroup(viewId)

    private fun groupSource(game: Game): GroupSource = checkNotNull(sources[game]) { "$game has no groups" }
}
