package com.kos.roles

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensureNotNull
import com.kos.common.error.NotFound
import com.kos.common.error.respondWithHandledError
import com.kos.plugins.UserWithActivities
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.rolesRouting(
    rolesController: RolesController
) {
    authenticate("auth-jwt") {
        route("/roles") {
            get {
                val userWithActivities = call.principal<UserWithActivities>()
                rolesController.getRoles(userWithActivities?.name, userWithActivities?.activities.orEmpty()).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.OK, it)
                })
            }
            route("/{role}") {
                get {
                    val userWithActivities = call.principal<UserWithActivities>()
                    either {
                        rolesController.getRole(
                            userWithActivities?.name,
                            userWithActivities?.activities.orEmpty(),
                            parameterToRole(call.parameters["role"].orEmpty()).bind()
                        ).bind()
                    }.fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }
                put {
                    val userWithActivities = call.principal<UserWithActivities>()
                    either {
                        rolesController.setActivities(
                            userWithActivities?.name,
                            userWithActivities?.activities.orEmpty(),
                            parameterToRole(call.parameters["role"].orEmpty()).bind(),
                            call.receive()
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
}

fun parameterToRole(value: String): Either<NotFound, Role> =
    either { ensureNotNull(Role.entries.find { it.toString() == value }) { NotFound(value) } }
