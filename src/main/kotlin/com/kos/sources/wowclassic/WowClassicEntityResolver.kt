package com.kos.sources.wowclassic

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.recover
import arrow.fx.coroutines.parMapUnordered
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.common.WithLogger
import com.kos.common.split
import com.kos.entities.EntityResolver
import com.kos.entities.domain.Entity
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.domain.ResolvedEntities
import com.kos.entities.domain.WowCharacter
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.classicMode
import com.kos.entities.repository.EntitiesRepository
import com.kos.entities.repository.getCurrentAndNewEntities
import com.kos.views.Game
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class WowClassicEntityResolver(
    private val repo: EntitiesRepository,
    private val blizzardClient: BlizzardClient
) : EntityResolver, WithLogger("WowClassicResolver") {

    private sealed interface Resolution {
        data class New(val request: InsertEntityRequest, val alias: String?) : Resolution
        data class Tracked(val entity: Entity, val alias: String?) : Resolution
    }

    override suspend fun resolve(requested: List<EntityRequest>): ResolvedEntities {
        val (hardcore, byName) = requested.map { it as WowEntityRequest }.partition { it.isHardcore }
        val (newRequests, existing) = repo.getCurrentAndNewEntities(byName, Game.WOW_CLASSIC)

        val (unchecked, resolutions) = (newRequests.map { it as WowEntityRequest } + hardcore).asFlow()
            .parMapUnordered(10) { req ->
                if (req.isHardcore) resolveHardcoreCharacter(req) else resolveNewCharacter(req)
            }
            .toList()
            .split()

        return ResolvedEntities(
            entities = resolutions.filterIsInstance<Resolution.New>().map { it.request to it.alias },
            existing = existing.map { it.value to it.alias } +
                resolutions.filterIsInstance<Resolution.Tracked>().map { it.entity to it.alias },
            unchecked = unchecked
        )
    }

    private suspend fun resolveNewCharacter(req: WowEntityRequest): Either<EntityRequest, Resolution?> =
        either {
            lookUpProfile(req)?.let { profile -> Resolution.New(req.identifiedBy(profile), req.alias) }
        }

    private suspend fun resolveHardcoreCharacter(req: WowEntityRequest): Either<EntityRequest, Resolution?> =
        either {
            trackedById(req)?.let { return@either Resolution.Tracked(it, req.alias) }

            lookUpProfile(req)?.let { profile ->
                val identified = req.identifiedBy(profile)
                trackedById(identified)
                    ?.let { Resolution.Tracked(followRename(it, identified), req.alias) }
                    ?: Resolution.New(identified, req.alias)
            }
        }

    private suspend fun Raise<EntityRequest>.lookUpProfile(req: WowEntityRequest): WowCharacter? =
        recover({
            blizzardClient.getClassicProfile(req.classicMode, req.region, req.realm, req.name).bind()
        }) { error ->
            if (error is NotFound) null
            else {
                logger.warn("Couldn't check whether $req exists: $error")
                raise(req)
            }
        }

    private suspend fun trackedById(req: WowEntityRequest): WowEntity? =
        req.blizzardId?.let { repo.get(req as InsertEntityRequest, Game.WOW_CLASSIC) as WowEntity? }

    private suspend fun followRename(tracked: WowEntity, identified: WowEntityRequest): WowEntity {
        val current = tracked.copy(name = identified.name.lowercase(), realm = identified.realm)
        if (current != tracked) repo.update(tracked.id, identified, Game.WOW_CLASSIC)
        return current
    }

    private val WowEntityRequest.isHardcore: Boolean
        get() = classicMode == WowClassicMode.ERA_HARDCORE

    private fun WowEntityRequest.identifiedBy(profile: WowCharacter) =
        WowEntityRequest(name, region, realm, profile.id, mode = mode)
}
