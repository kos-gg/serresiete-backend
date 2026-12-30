package com.kos.passwords

import com.kos.common.error.respondWithHandledError
import com.kos.plugins.UserWithActivities
import com.kos.plugins.logins
import com.kos.plugins.passwordResets
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.passwordsRouting(passwordsController: PasswordsController) {
    route("/credentials/password-reset") {
        rateLimit(passwordResets) {
            authenticate("auth-jwt") {
                post {
                    val userWithActivities = call.principal<UserWithActivities>()
                    passwordsController.requestReset(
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
            post("/completion") {
                val userWithActivities = call.principal<UserWithActivities>()
                passwordsController.completeReset(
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
    rateLimit(logins) {
        authenticate("auth-jwt") {
            post("/credentials/password-change") {
                val userWithActivities = call.principal<UserWithActivities>()
                passwordsController.changePassword(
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
