package com.kos.tasks

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound
import com.kos.views.ViewsService

class TasksController(
    private val tasksService: TasksService,
    private val viewsService: ViewsService
) {

    suspend fun runTask(
        client: String?,
        taskRequest: TaskRequest,
        activities: Set<Activity>
    ): Either<ControllerError, String> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(canRunTask(client, taskRequest, activities)) { NotEnoughPermissions(client) }
        tasksService.runTask(taskRequest.type, taskRequest.arguments)
    }

    suspend fun getTasks(
        client: String?,
        activities: Set<Activity>,
        query: GetTasksQuery
    ): Either<ControllerError, GetTasksResponse> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getTasks)) {
                    val response = tasksService.getTasks(query)
                    Either.Right(response.copy(records = response.records.map { it.visibleTo(activities) }))
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun getTask(client: String?, id: String, activities: Set<Activity>): Either<ControllerError, Task> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                when (val maybeTask = tasksService.getTask(id)) {
                    null -> Either.Left(NotFound(id))
                    else -> {
                        if (activities.contains(Activities.getTask)) Either.Right(maybeTask.visibleTo(activities))
                        else Either.Left(NotEnoughPermissions(client))
                    }
                }
            }
        }
    }

    private suspend fun canRunTask(client: String, taskRequest: TaskRequest, activities: Set<Activity>): Boolean =
        Activities.runTask in activities
                || (Activities.syncOwnView in activities && isSyncOfOwnView(client, taskRequest))

    private suspend fun isSyncOfOwnView(client: String, taskRequest: TaskRequest): Boolean {
        if (taskRequest.type != TaskType.CACHE_GAME_VIEW_DATA_TASK) return false
        val viewId = taskRequest.arguments?.get("viewId") ?: return false
        return client in viewsService.getSimple(viewId)?.owners.orEmpty()
    }

    private fun Task.visibleTo(activities: Set<Activity>): Task =
        if (activities.contains(Activities.getTaskErrors)) this else copy(error = null)
}
