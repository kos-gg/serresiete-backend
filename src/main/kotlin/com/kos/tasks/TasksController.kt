package com.kos.tasks

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound

class TasksController(private val tasksService: TasksService) {

    suspend fun runTask(
        client: String?,
        taskRequest: TaskRequest,
        activities: Set<Activity>
    ): Either<ControllerError, String> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.runTask)) {
                    Either.Right(tasksService.runTask(taskRequest.type, taskRequest.arguments))
                } else if (taskRequest.type == TaskType.CACHE_GAME_VIEW_DATA_TASK && activities.contains(Activities.runViewSyncTask)) {
                    val arguments = taskRequest.arguments.orEmpty() + ("client" to client)
                    Either.Right(tasksService.runTask(taskRequest.type, arguments))
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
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

    private fun Task.visibleTo(activities: Set<Activity>): Task =
        if (activities.contains(Activities.getTaskErrors)) this else copy(error = null)
}
