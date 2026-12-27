package com.kos.registrations

import com.kos.common.error.respondWithHandledError
import com.kos.plugins.UserWithActivities
import com.kos.plugins.registrations
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.registrationsRouting(registrationsController: RegistrationsController) {
    route("/registrations") {
        rateLimit(registrations) {
            authenticate("auth-jwt") {
                post {
                    val userWithActivities = call.principal<UserWithActivities>()
                    registrationsController.request(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.receive<RegistrationRequest>().normalized()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.Accepted)
                    })
                }
            }
        }
        authenticate("auth-jwt") {
            get {
                val userWithActivities = call.principal<UserWithActivities>()
                registrationsController.getRegistrations(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.OK, it)
                })
            }
            post("/completion") {
                val userWithActivities = call.principal<UserWithActivities>()
                registrationsController.complete(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive<RegistrationCompletionRequest>().normalized()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.Created)
                })
            }
            post("/approvals") {
                val userWithActivities = call.principal<UserWithActivities>()
                registrationsController.approve(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.Accepted, it)
                })
            }
            post("/rejections") {
                val userWithActivities = call.principal<UserWithActivities>()
                registrationsController.reject(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.NoContent)
                })
            }
        }
    }
}
