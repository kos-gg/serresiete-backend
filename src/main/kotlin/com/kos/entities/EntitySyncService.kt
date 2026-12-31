package com.kos.entities

import arrow.core.Either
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
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import com.kos.common.error.NotFound as EntityNotFound
import kotlin.time.Duration as KotlinDuration

class EntitySyncService(
    private val entitiesService: EntitiesService,
    private val entitySynchronizerProvider: EntitySynchronizerProvider,
    private val leases: LeasesRepository,
    maxSimultaneousSyncs: Int,
    private val maxWaitForSlot: KotlinDuration = 5.seconds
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
            entitiesService.getLatestData(request, game)?.takeUnless { it.isTooOld } ?: syncInSlot(request, game).bind()
        } finally {
            withContext(NonCancellable) { lease.release() }
        }
    }

    private suspend fun syncInSlot(request: EntityRequest, game: Game): Either<ControllerError, CachedData> = either {
        // Set inside the wait, so a slot obtained just as the wait ends is still released.
        val hasSlot = AtomicBoolean(false)
        try {
            withTimeoutOrNull(maxWaitForSlot) {
                slots.acquire()
                hasSlot.set(true)
            }
            ensure(hasSlot.get()) { TooManyEntitySyncs }
            val (synced, duration) = measureTimedValue { fetchData(request, game) }
            logger.info("Synced $request in ${duration.inWholeMilliseconds}ms: ${synced.fold({ it }, { "ok" })}")
            synced.bind()
        } finally {
            if (hasSlot.get()) slots.release()
        }
    }

    private suspend fun fetchData(request: EntityRequest, game: Game): Either<ControllerError, CachedData> = either {
        val entity = resolve(request, game).bind()
        entitySynchronizerProvider.synchronizerFor(game).synchronize(listOf(entity)).firstOrNull()?.let { failure ->
            raise(
                if (failure is ThirdPartyCallFailed && failure.cause is NotFound) EntityWithoutData(request.name)
                else ThirdPartyUnavailable
            )
        }
        checkNotNull(entitiesService.getLatestData(entity.toRequest(), game)) { "$entity synced without data" }
    }

    private suspend fun resolve(request: EntityRequest, game: Game): Either<ControllerError, Entity> = either {
        val resolved = entitiesService.resolveEntities(listOf(request), game)
        ensure(resolved.unchecked.isEmpty()) { ThirdPartyUnavailable }
        resolved.existing.firstOrNull()?.first
            ?: resolved.entities.firstOrNull()?.let { entitiesService.insertOrRename(it.first, game) }
            ?: raise(EntityNotFound(request.name))
    }
}
