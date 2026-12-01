package com.kos.eventsourcing.subscriptions

import arrow.core.Either
import arrow.core.raise.either
import com.kos.common.error.BadRequest
import com.kos.common.error.respondWithHandledError
import com.kos.plugins.UserWithActivities
import io.ktor.http.HttpStatusCode.Companion.NoContent
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.subscriptionsRouting(eventSubscriptionController: EventSubscriptionController) {
    route("subscriptions") {
        authenticate("auth-jwt") {
            get {
                val userWithActivities = call.principal<UserWithActivities>()

                eventSubscriptionController.getEventSubscriptions(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(OK, it)
                })
            }
            post("/{name}/retry") {
                val userWithActivities = call.principal<UserWithActivities>()

                eventSubscriptionController.retry(
                    userWithActivities?.name,
                    userWithActivities?.activities.orEmpty(),
                    call.parameters["name"].orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(NoContent)
                })
            }
            post("/{name}/skip") {
                val userWithActivities = call.principal<UserWithActivities>()

                either {
                    val request = Either.catch { call.receive<SkipEventRequest>() }
                        .mapLeft { BadRequest("The body must have the version of the event to skip") }
                        .bind()
                    eventSubscriptionController.skip(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        call.parameters["name"].orEmpty(),
                        request
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(NoContent)
                })
            }
        }
    }
}
