package com.kos.credentials

import com.kos.common.error.respondWithHandledError
import com.kos.passwordresets.PasswordResetRequest
import com.kos.passwordresets.normalized
import com.kos.plugins.UserWithActivities
import com.kos.plugins.passwordResets
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.credentialsRouting(credentialsController: CredentialsController) {
    rateLimit(passwordResets) {
        authenticate("auth-jwt") {
            post("/credentials/password-reset") {
                val userWithActivities = call.principal<UserWithActivities>()
                credentialsController.requestPasswordReset(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive<PasswordResetRequest>().normalized()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.Accepted)
                })
            }
        }
    }
    authenticate("auth-jwt") {
        route("/credentials") {
            post("/password-reset/completion") {
                val userWithActivities = call.principal<UserWithActivities>()
                credentialsController.completePasswordReset(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.NoContent)
                })
            }
            post {
                val userWithActivities = call.principal<UserWithActivities>()
                credentialsController.createCredential(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.receive<CreateCredentialRequest>().normalized()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.Created)
                })
            }
            get {
                val userWithActivities = call.principal<UserWithActivities>()
                credentialsController.getCredentials(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(HttpStatusCode.OK, it)
                })
            }
            route("/{user}") {
                delete {
                    val userWithActivities = call.principal<UserWithActivities>()
                    credentialsController.deleteCredential(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.userName()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.NoContent)
                    })
                }
                get {
                    val userWithActivities = call.principal<UserWithActivities>()
                    credentialsController.getCredential(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.userName()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.OK, it)
                    })
                }
                put {
                    val userWithActivities = call.principal<UserWithActivities>()
                    credentialsController.editCredential(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.userName(),
                        call.receive()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.NoContent)
                    })
                }
                patch {
                    val userWithActivities = call.principal<UserWithActivities>()
                    credentialsController.patchCredential(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.userName(),
                        call.receive()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.NoContent)
                    })
                }
                post("/tokens") {
                    val userWithActivities = call.principal<UserWithActivities>()
                    credentialsController.createCredentialToken(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.userName()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.respond(HttpStatusCode.Created, it)
                    })
                }
            }
        }
    }
}

private fun ApplicationCall.userName(): String = parameters["user"].orEmpty().lowercase()
