package com.kos.entities

import com.kos.common.WithLogger
import com.kos.datacache.CachedData
import com.kos.datacache.DataCacheService
import com.kos.entities.domain.*
import com.kos.entities.repository.EntitiesRepository
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.RequestToBeSynced
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.views.Game
import java.util.*

data class EntitiesService(
    private val entitiesRepository: EntitiesRepository,
    private val entitiesResolverProvider: EntityResolverProvider,
    private val dataCacheService: DataCacheService,
    private val eventStore: EventStore,
) : WithLogger("EntitiesService") {

    suspend fun getOrSync(request: Pair<EntityRequest, Game>, owner: String): EntityDataResponse {

        suspend fun syncOperation(entityId: Long): Operation {
            val eventData = RequestToBeSynced(request.first, request.second)
            return eventStore.save(Event("/entity/$entityId", UUID.randomUUID().toString(), eventData, owner))
        }

        return when (val maybeEntity = entitiesRepository.get(request.first, request.second)) {
            null -> EntityDataResponse(null, syncOperation(-1))

            else -> {
                when (val cached = dataCacheService.getLatest(maybeEntity.id)) {
                    null -> EntityDataResponse(null, syncOperation(maybeEntity.id))

                    else -> {
                        if (cached.isTooOld) {
                            EntityDataResponse(cached.data, syncOperation(maybeEntity.id))
                        } else {
                            EntityDataResponse(cached.data, null)
                        }
                    }
                }
            }
        }
    }

    suspend fun getLatestData(request: EntityRequest, game: Game): CachedData? =
        entitiesRepository.get(request, game)?.let { dataCacheService.getLatest(it.id) }

    suspend fun searchWow(namePrefix: String): SearchEntitiesResponse {
        val characters = entitiesRepository.searchWow(namePrefix, MAX_SEARCH_RESULTS)
        val summaries = dataCacheService.getLatestAs(characters.map { it.id }, Game.WOW, WowSummary.serializer())
        return SearchEntitiesResponse(
            characters.map { SearchedWowEntity(it.name, it.region, it.realm, summaries[it.id]) }
        )
    }

    // The first word is the start of the name and the rest, if any, the start of the surname.
    suspend fun searchWowForever(text: String): SearchEntitiesResponse {
        val characters = entitiesRepository.searchWowForever(
            text.substringBefore(' '),
            text.substringAfter(' ', "").trim(),
            MAX_SEARCH_RESULTS
        )
        val summaries =
            dataCacheService.getLatestAs(characters.map { it.id }, Game.WOW_FOREVER, WowForeverSummary.serializer())
        return SearchEntitiesResponse(
            characters.map { SearchedWowForeverEntity(it.name, it.surname, it.region, summaries[it.id]) }
        )
    }

    // A renamed character keeps its Blizzard id, so its row is renamed instead of saving the character twice.
    suspend fun insertOrRename(entity: InsertEntityRequest, game: Game): Entity =
        when (val known = entitiesRepository.get(entity, game)) {
            null -> entitiesRepository.insert(listOf(entity), game).first()
            else -> {
                entitiesRepository.update(known.id, entity, game)
                checkNotNull(entitiesRepository.get(known.id, game)) { "$known disappeared while renaming it" }
            }
        }

    suspend fun exists(
        requestedEntities: List<EntityRequest>,
        game: Game
    ): EntitiesExistResponse {
        val resolved = resolveEntities(requestedEntities, game)
        val exist = (resolved.entities.map { it.first.toRequest() } + resolved.existing.map { it.first.toRequest() })
            .map { it.toResponse() }
        val unchecked = resolved.unchecked.map { it.toResponse() }
        val nonExisting = requestedEntities.map { it.toResponse() }.filterNot { it in exist || it in unchecked }

        return EntitiesExistResponse(
            exist = exist,
            nonExisting = nonExisting,
            unchecked = unchecked
        )
    }

    suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse =
        entitiesRepository.getTracked(query)

    suspend fun resolveEntities(requestedEntities: List<EntityRequest>, game: Game): ResolvedEntities =
        entitiesResolverProvider.resolverFor(game).resolve(requestedEntities)

    suspend fun get(id: Long, game: Game): Entity? = entitiesRepository.get(id, game)
    suspend fun get(game: Game): List<Entity> = entitiesRepository.get(game)

    suspend fun insert(entities: List<InsertEntityRequest>, game: Game) = entitiesRepository.insert(entities, game)
    suspend fun getViewsFromEntity(id: Long, game: Game?): List<String> =
        entitiesRepository.getViewsFromEntity(id, game)

    suspend fun delete(id: Long): Unit = entitiesRepository.delete(id)
}