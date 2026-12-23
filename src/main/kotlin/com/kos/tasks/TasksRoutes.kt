package com.kos.tasks

import arrow.core.Either
import arrow.core.raise.either
import com.kos.common.error.InvalidQueryParameter
import com.kos.common.error.respondWithHandledError
import com.kos.common.recoverToEither
import com.kos.plugins.UserWithActivities
import com.kos.plugins.syncTriggers
import com.kos.views.parsePositiveIntQueryParam
import io.ktor.http.*
import io.ktor.http.HttpHeaders.Location
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.tasksRouting(tasksController: TasksController) {

    authenticate("auth-jwt") {
        route("/tasks") {
            rateLimit(syncTriggers) {
                post {
                    val userWithActivities = call.principal<UserWithActivities>()
                    tasksController.runTask(
                        userWithActivities?.name,
                        call.receive(),
                        userWithActivities?.activities.orEmpty()
                    ).fold({
                        call.respondWithHandledError(it)
                    }, {
                        call.response.headers.append(Location, "/tasks/$it")
                        call.respond(HttpStatusCode.Created, mapOf("id" to it))
                    })
                }
            }
            get {
                val userWithActivities = call.principal<UserWithActivities>()
                either {
                    tasksController.getTasks(
                        userWithActivities?.name,
                        userWithActivities?.activities.orEmpty(),
                        parametersToTasksQuery(call.request.queryParameters).bind()
                    ).bind()
                }.fold({
                    call.respondWithHandledError(it)
                }, {
                    call.respond(OK, it)
                })
            }
            route("/{id}") {
                get {
                    val userWithActivities = call.principal<UserWithActivities>()
                    tasksController.getTask(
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
}

fun parametersToTasksQuery(parameters: Parameters): Either<InvalidQueryParameter, GetTasksQuery> =
    either {
        GetTasksQuery(
            parameters["type"].recoverToEither(
                { InvalidQueryParameter("type", it, TaskType.entries.map { taskType -> taskType.toString() }) },
                { TaskType.fromString(it) }
            ).bind(),
            parameters["status"].recoverToEither(
                { InvalidQueryParameter("status", it, Status.entries.map { status -> status.toString() }) },
                { statuses -> either { statuses.split(",").map { Status.fromString(it).bind() }.toSet() } }
            ).bind(),
            parsePositiveIntQueryParam("page", parameters["page"]).bind(),
            parsePositiveIntQueryParam("limit", parameters["limit"]).bind(),
            parameters["include"] == "metadata"
        )
    }
