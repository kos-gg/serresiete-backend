package com.kos.entities

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.EntitiesDoNotMatchGame
import com.kos.common.error.EntityInUse
import com.kos.common.error.InvalidRegion
import com.kos.common.error.MissingMode
import com.kos.common.error.MissingSurname
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound
import com.kos.datacache.CachedData
import com.kos.datacache.DataCacheService
import com.kos.entities.domain.EntitiesExistResponse
import com.kos.entities.domain.EntityDataResponse
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.GetTrackedEntitiesQuery
import com.kos.entities.domain.GetTrackedEntitiesResponse
import com.kos.entities.domain.MIN_SEARCH_LENGTH
import com.kos.entities.domain.SearchEntitiesResponse
import com.kos.entities.domain.SyncedEntityResponse
import com.kos.entities.domain.belongsTo
import com.kos.entities.domain.hasValidRegion
import com.kos.entities.domain.missesMode
import com.kos.entities.domain.missesSurname
import com.kos.common.error.BadRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.domain.isBlizzardRegion
import com.kos.entities.groups.GroupLookup
import com.kos.entities.groups.GroupsService
import com.kos.views.Game

class EntitiesController(
    private val dataCacheService: DataCacheService,
    private val entitiesService: EntitiesService,
    private val groupsService: GroupsService,
    private val entitySyncService: EntitySyncService
) {
    suspend fun getEntityData(
        client: String?,
        activities: Set<Activity>,
        maybeSearchRequestAndGame: Pair<EntityRequest, Game>
    ): Either<ControllerError, EntityDataResponse> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.searchEntity)) {
                    Either.Right(entitiesService.getOrSync(maybeSearchRequestAndGame, client))
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun getLatestData(
        client: String?,
        activities: Set<Activity>,
        request: EntityRequest,
        game: Game
    ): Either<ControllerError, SyncedEntityResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.searchEntity)) { NotEnoughPermissions(client) }
        ensureNotNull(entitiesService.getLatestData(request, game)) { NotFound(request.name) }.toResponse()
    }

    suspend fun search(
        client: String?,
        activities: Set<Activity>,
        name: String,
        game: Game
    ): Either<ControllerError, SearchEntitiesResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.searchEntity)) { NotEnoughPermissions(client) }
        ensure(game == Game.WOW || game == Game.WOW_FOREVER) {
            BadRequest("Entities can't be searched by name for $game")
        }
        ensure(name.length >= MIN_SEARCH_LENGTH) { BadRequest("Name must have at least $MIN_SEARCH_LENGTH letters") }
        if (game == Game.WOW_FOREVER) entitiesService.searchWowForever(name) else entitiesService.searchWow(name)
    }

    suspend fun sync(
        client: String?,
        activities: Set<Activity>,
        entity: EntityRequest,
        game: Game
    ): Either<ControllerError, SyncedEntityResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.searchEntity)) { NotEnoughPermissions(client) }
        ensure(game == Game.WOW || game == Game.WOW_FOREVER) {
            BadRequest("Entities can't be synced on demand for $game")
        }
        ensure(entity.belongsTo(game)) { EntitiesDoNotMatchGame }
        ensure(entity.hasValidRegion()) { InvalidRegion }
        ensure(!entity.missesSurname()) { MissingSurname }
        entitySyncService.sync(entity, game).bind().toResponse()
    }

    private fun CachedData.toResponse() = SyncedEntityResponse(data, lastSyncedAt)

    suspend fun exists(
        client: String?,
        activities: Set<Activity>,
        entities: List<EntityRequest>,
        game: Game,
    ): Either<ControllerError, EntitiesExistResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.checkEntitiesExist)) { NotEnoughPermissions(client) }
        ensure(entities.all { it.belongsTo(game) }) { EntitiesDoNotMatchGame }
        ensure(entities.all { it.hasValidRegion() }) { InvalidRegion }
        ensure(entities.none { it.missesSurname() }) { MissingSurname }
        ensure(entities.none { it.missesMode(game) }) { MissingMode }
        entitiesService.exists(entities, game)
    }

    suspend fun getTrackedEntities(
        client: String?,
        activities: Set<Activity>,
        query: GetTrackedEntitiesQuery
    ): Either<ControllerError, GetTrackedEntitiesResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.getAnyEntities)) { NotEnoughPermissions(client) }
        entitiesService.getTracked(query)
    }

    suspend fun deleteEntity(
        client: String?,
        activities: Set<Activity>,
        id: Long,
        game: Game
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.deleteAnyEntity)) { NotEnoughPermissions(client) }
        ensureNotNull(entitiesService.get(id, game)) { NotFound(id.toString()) }
        val views = entitiesService.getViewsFromEntity(id, null).size
        ensure(views == 0) { EntityInUse(views) }
        dataCacheService.deleteByEntity(id, game)
        entitiesService.delete(id)
    }

    suspend fun groupExists(
        client: String?,
        activities: Set<Activity>,
        name: String,
        region: String,
        realm: String?,
        game: Game,
        mode: WowClassicMode? = null,
    ): Either<ControllerError, GroupLookup> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.checkEntitiesExist)) { NotEnoughPermissions(client) }
        ensure(isBlizzardRegion(region)) { InvalidRegion }
        when (game) {
            Game.WOW -> {
                val guildRealm = ensureNotNull(realm) { BadRequest("Realm is required to check a wow guild") }
                ensure(mode == null) { BadRequest("Wow guilds have no mode") }
                groupsService.exists(WowEntityRequest(name, region, guildRealm), game).bind()
            }

            Game.WOW_FOREVER -> {
                ensure(realm == null) { BadRequest("Wow forever guilds have no realm") }
                ensure(mode == null) { BadRequest("Wow forever guilds have no mode") }
                groupsService.exists(WowForeverEntityRequest(name = name, region = region), game).bind()
            }

            Game.WOW_CLASSIC -> {
                val guildRealm = ensureNotNull(realm) { BadRequest("Realm is required to check a wow classic guild") }
                val classicMode = ensureNotNull(mode?.takeIf { it.isClassic }) {
                    BadRequest("A wow classic mode is required to check a wow classic guild")
                }
                groupsService.exists(WowEntityRequest(name, region, guildRealm, mode = classicMode), game).bind()
            }

            Game.LOL -> raise(BadRequest("Guild existence can't be checked for $game"))
        }
    }
}
