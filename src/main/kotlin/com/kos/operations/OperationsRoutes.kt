package com.kos.operations

import arrow.core.Either
import arrow.core.raise.either
import com.kos.common.error.InvalidQueryParameter
import com.kos.common.error.respondWithHandledError
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.plugins.UserWithActivities
import com.kos.views.parsePositiveIntQueryParam
import io.ktor.http.*
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.operationsRouting(operationsController: OperationsController) {
    route("/operations") {
        authenticate("auth-jwt") {
            get {
                val userWithActivities = call.principal<UserWithActivities>()
                either {
                    operationsController.getOperations(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        parametersToOperationsQuery(call.request.queryParameters).bind()
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(OK, it)
                })
            }
            get("/{id}") {
                val userWithActivities = call.principal<UserWithActivities>()
                operationsController.getOperationStatus(
                    userWithActivities?.name,
                    call.parameters["id"].orEmpty(),
                    userWithActivities?.activities.orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(OK, it)
                })
            }
            get("/{id}/events") {
                val userWithActivities = call.principal<UserWithActivities>()
                operationsController.getOperationEvents(
                    userWithActivities?.name,
                    call.parameters["id"].orEmpty(),
                    userWithActivities?.activities.orEmpty()
                ).fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(OK, it)
                })
            }
        }
    }
}

fun parametersToOperationsQuery(parameters: Parameters): Either<InvalidQueryParameter, GetOperationsQuery> =
    either {
        GetOperationsQuery(
            parameters["owner"],
            parameters["aggregateRoot"],
            parameters["operationId"],
            parsePositiveIntQueryParam("page", parameters["page"]).bind(),
            parsePositiveIntQueryParam("limit", parameters["limit"]).bind(),
            parameters["include"] == "metadata"
        )
    }
