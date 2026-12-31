package com.kos.entities

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.kos.clients.NotFound
import com.kos.common.WithLogger
import com.kos.common.error.ControllerError
import com.kos.common.error.EntityAlreadySyncing
import com.kos.common.error.EntityWithoutData
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.common.error.TooManyEntitySyncs
import com.kos.datacache.CachedData
import com.kos.entities.domain.Entity
import com.kos.entities.domain.EntityRequest
import com.kos.entities.sync.EntitySynchronizerProvider
import com.kos.leases.Lease
import com.kos.leases.LeasesRepository
import com.kos.views.Game
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.UUID
import kotlin.time.measureTimedValue
import com.kos.common.error.NotFound as EntityNotFound

class EntitySyncService(
    private val entitiesService: EntitiesService,
    private val entitySynchronizerProvider: EntitySynchronizerProvider,
    private val leases: LeasesRepository,
    maxSimultaneousSyncs: Int
) : WithLogger("EntitySyncService") {

    private val slots = Semaphore(maxSimultaneousSyncs)

    suspend fun sync(request: EntityRequest, game: Game): Either<ControllerError, CachedData> = either {
        val lease = Lease(
            leases,
            "entity-sync:$game:${request.toResponse()}",
            UUID.randomUUID().toString(),
            Duration.ofMinutes(5)
        )
        ensure(lease.acquireOrRenew()) { EntityAlreadySyncing }
        try {
            entitiesService.getLatestData(request, game)?.takeUnless { it.isTooOld } ?: syncInSlot(request, game)
        } finally {
            withContext(NonCancellable) { lease.release() }
        }
    }

    private suspend fun Raise<ControllerError>.syncInSlot(request: EntityRequest, game: Game): CachedData {
        ensure(slots.tryAcquire()) { TooManyEntitySyncs }
        try {
            val (synced, duration) = measureTimedValue { either { fetchData(request, game) } }
            logger.info("Synced $request in ${duration.inWholeMilliseconds}ms: ${synced.fold({ it }, { "ok" })}")
            return synced.bind()
        } finally {
            slots.release()
        }
    }

    private suspend fun Raise<ControllerError>.fetchData(request: EntityRequest, game: Game): CachedData {
        val entity = resolve(request, game)
        entitySynchronizerProvider.synchronizerFor(game).synchronize(listOf(entity)).firstOrNull()?.let { failure ->
            raise(
                if (failure is ThirdPartyCallFailed && failure.cause is NotFound) EntityWithoutData(request.name)
                else ThirdPartyUnavailable
            )
        }
        return checkNotNull(entitiesService.getLatestData(entity.toRequest(), game)) { "$entity synced without data" }
    }

    private suspend fun Raise<ControllerError>.resolve(request: EntityRequest, game: Game): Entity {
        val resolved = entitiesService.resolveEntities(listOf(request), game)
        ensure(resolved.unchecked.isEmpty()) { ThirdPartyUnavailable }
        return resolved.existing.firstOrNull()?.first
            ?: resolved.entities.firstOrNull()?.let { entitiesService.insertOrRename(it.first, game) }
            ?: raise(EntityNotFound(request.name))
    }
}
