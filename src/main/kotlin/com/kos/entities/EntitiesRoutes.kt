package com.kos.entities

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.common.error.*
import com.kos.entities.domain.*
import com.kos.plugins.UserWithActivities
import com.kos.plugins.entitySearches
import com.kos.plugins.externalLookups
import com.kos.plugins.syncTriggers
import com.kos.views.Game
import com.kos.views.parsePositiveIntQueryParam
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.entitiesRouting(
    entitiesController: EntitiesController
) {
    authenticate("auth-jwt") {
        route("/entities") {
            rateLimit(externalLookups) {
                get {
                    parametersToEntityRequest(call.request.queryParameters).fold(
                        ifLeft = { call.respondWithHandledError(it) },
                        ifRight = { entityWithGame ->
                            val userWithActivities = call.principal<UserWithActivities>()
                            entitiesController.getEntityData(
                                userWithActivities?.name,
                                userWithActivities?.activities.orEmpty(),
                                entityWithGame
                            ).fold({
                                call.respondWithHandledError(it)
                            }, {
                                call.respond(HttpStatusCode.OK, it)
                            })
                        }
                    )
                }

                post("/exists") {
                    val request = call.receive<EntitiesExistRequest>().normalized()
                    val userWithActivities = call.principal<UserWithActivities>()

                    entitiesController.exists(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        request.entities,
                        request.game
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }

                post("/exists/guild") {
                    val request = call.receive<GuildExistsRequest>().normalized()
                    val userWithActivities = call.principal<UserWithActivities>()

                    entitiesController.groupExists(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        request.name,
                        request.region,
                        request.realm,
                        request.game,
                        request.mode
                    ).map { it.toGuildExistsResponse() }.fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }

                post("/groups/exists") {
                    val request = call.receive<GroupExistsRequest>().normalized()
                    val userWithActivities = call.principal<UserWithActivities>()

                    entitiesController.groupExists(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        request.name,
                        request.region,
                        request.realm,
                        request.game,
                        request.mode
                    ).map { it.toGroupExistsResponse() }.fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }
            }

            rateLimit(entitySearches) {
                get("/search") {
                    val userWithActivities = call.principal<UserWithActivities>()
                    either {
                        val (name, game) = parametersToSearch(call.request.queryParameters).bind()
                        entitiesController.search(
                            userWithActivities?.name,
                            userWithActivities?.activities.orEmpty(),
                            name,
                            game
                        ).bind()
                    }.fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }
            }

            rateLimit(syncTriggers) {
                post("/sync") {
                    val request = call.receive<SyncEntityRequest>().normalized()
                    val userWithActivities = call.principal<UserWithActivities>()

                    entitiesController.sync(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        request.entity,
                        request.game
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }
            }

            get("/data") {
                val userWithActivities = call.principal<UserWithActivities>()
                either {
                    val (request, game) = parametersToEntityRequest(call.request.queryParameters).bind()
                    entitiesController.getLatestData(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        request,
                        game
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.OK, it)
                })
            }

            get("/tracked") {
                val userWithActivities = call.principal<UserWithActivities>()
                either {
                    val query = parametersToTrackedEntitiesQuery(call.request.queryParameters).bind()
                    entitiesController.getTrackedEntities(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        query
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.OK, it)
                })
            }

            delete("/{game}/{id}") {
                val userWithActivities = call.principal<UserWithActivities>()
                either {
                    val (game, id) = parametersToDeleteEntityRequest(call.parameters).bind()
                    entitiesController.deleteEntity(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        id,
                        game
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.NoContent)
                })
            }
        }
    }
}

fun parametersToSearch(parameters: Parameters): Either<ControllerError, Pair<String, Game>> =
    either {
        val gameValue = parameters["game"]
        val game = ensureNotNull(gameValue?.let { Game.fromString(it).getOrNull() }) {
            InvalidQueryParameter("game", gameValue ?: "null", Game.entries.map { it.toString() })
        }
        val name = ensureNotNull(parameters["name"]) { BadRequest("Name is required to search entities") }
        name.trim() to game
    }

fun parametersToTrackedEntitiesQuery(parameters: Parameters): Either<InvalidQueryParameter, GetTrackedEntitiesQuery> =
    either {
        val gameParameter = "game"
        val gameValue = parameters[gameParameter]
        val game = ensureNotNull(gameValue?.let { Game.fromString(it).getOrNull() }) {
            InvalidQueryParameter(gameParameter, gameValue ?: "null", Game.entries.map { it.toString() })
        }
        val page = parsePositiveIntQueryParam("page", parameters["page"]).bind()
        val limit = parsePositiveIntQueryParam("limit", parameters["limit"]).bind()
        val includeMetadata = parameters["include"] == "metadata"

        GetTrackedEntitiesQuery(game, parameters["name"], page, limit, includeMetadata)
    }

fun parametersToDeleteEntityRequest(parameters: Parameters): Either<ControllerError, Pair<Game, Long>> =
    either {
        val gameValue = parameters["game"]
        val game = ensureNotNull(gameValue?.let { Game.fromString(it).getOrNull() }) {
            InvalidQueryParameter("game", gameValue ?: "null", Game.entries.map { it.toString() })
        }
        val idValue = parameters["id"]
        val id = ensureNotNull(idValue?.toLongOrNull()) { NotFound(idValue ?: "null") }
        game to id
    }

fun parametersToEntityRequest(parameters: Parameters): Either<BadRequest, Pair<EntityRequest, Game>> =
    either {
        val (request, game) = parametersToAnyRegionEntityRequest(parameters).bind()
        ensure(request.hasValidRegion()) { BadRequest("Invalid region for $game entity, must be one of eu, us, kr, tw") }
        request.normalized() to game
    }

private fun parametersToAnyRegionEntityRequest(parameters: Parameters): Either<BadRequest, Pair<EntityRequest, Game>> {
    return either {
        val name = parameters["name"]
        when (val game = parameters["game"]) {
            Game.WOW_CLASSIC.toString() -> {
                val region = parameters["region"]
                val realm = parameters["realm"]
                val mode = WowClassicMode.classicFromString(parameters["mode"])
                if (name == null || realm == null || region == null || mode == null)
                    raise(BadRequest("Incorrect search parameters for wow classic entity: name: $name, realm: $realm, region: $region, mode: ${parameters["mode"]}"))
                else Pair(WowEntityRequest(name, region, realm, mode = mode), Game.WOW_CLASSIC)
            }

            Game.WOW.toString() -> {
                val region = parameters["region"]
                val realm = parameters["realm"]
                if (name == null || realm == null || region == null)
                    raise(BadRequest("Incorrect search parameters for wow entity: name: $name, realm: $realm, region: $region"))
                else Pair(WowEntityRequest(name, region, realm), Game.WOW)
            }

            Game.WOW_FOREVER.toString() -> {
                val region = parameters["region"]
                val surname = parameters["surname"]
                if (name == null || surname == null || region == null)
                    raise(BadRequest("Incorrect search parameters for wow forever entity: name: $name, surname: $surname, region: $region"))
                else Pair(WowForeverEntityRequest(name, surname, region), Game.WOW_FOREVER)
            }

            Game.LOL.toString() -> {
                val tag = parameters["tag"]
                if (name == null || tag == null)
                    raise(BadRequest("Incorrect search parameters for lol entity: name: $name, tag: $tag"))
                else Pair(LolEntityRequest(name, tag), Game.LOL)
            }

            else -> raise(BadRequest("Unknown Game: $game"))
        }
    }
}