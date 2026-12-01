package com.kos.tasks

import arrow.core.Either
import com.kos.common.WithLogger
import com.kos.tasks.repository.TasksRepository
import com.kos.tasks.runners.TaskRunner
import com.kos.tasks.runners.TaskRunnerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.OffsetDateTime
import java.util.*

data class TasksService(
    private val tasksRepository: TasksRepository,
    private val taskRunnerProvider: TaskRunnerProvider
) : WithLogger("tasksService") {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun getTasks(query: GetTasksQuery): GetTasksResponse {
        val (totalCount, tasks) = tasksRepository.getTasks(query)
        return GetTasksResponse(totalCount?.let { TasksMetadata(it) }, tasks)
    }

    suspend fun getTask(id: String) = tasksRepository.getTask(id)

    suspend fun runTask(taskType: TaskType, arguments: Map<String, String>?): String = runTask(taskType, arguments) {}

    suspend fun runTask(taskType: TaskType, arguments: Map<String, String>?, onFinish: suspend () -> Unit): String {
        val taskRunner = checkNotNull(taskRunnerProvider.taskRunnerFor(taskType)) {
            "No runner found for task type $taskType"
        }
        val taskId = UUID.randomUUID().toString()

        tasksRepository.insertTask(Task(taskId, taskType, TaskStatus(Status.PENDING), OffsetDateTime.now()))

        scope.launch {
            try {
                runAndRecord(taskId, taskType, taskRunner, arguments)
            } finally {
                withContext(NonCancellable) { onFinish() }
            }
        }

        return taskId
    }

    private suspend fun runAndRecord(
        taskId: String,
        taskType: TaskType,
        taskRunner: TaskRunner,
        arguments: Map<String, String>?
    ) {
        val task = try {
            Either.catch { taskRunner.run(arguments) }
        } catch (e: CancellationException) {
            if (!scope.isActive) withContext(NonCancellable) {
                tasksRepository.updateTask(failed(taskId, taskType, arguments, TaskFailed(INTERRUPTED_DETAIL, isWarning = true)))
            }
            throw e
        }.fold(
            {
                logger.error("Task $taskType $taskId failed", it)
                failed(taskId, taskType, arguments, TaskFailed(it.stackTraceToString()))
            },
            { taskResult ->
                taskResult.fold(
                    { failed(taskId, taskType, arguments, it) },
                    { completed(taskId, taskType, it) }
                )
            }
        )
        tasksRepository.updateTask(task)
    }

    suspend fun shutdown() = scope.coroutineContext.job.cancelAndJoin()

    private fun failed(id: String, type: TaskType, arguments: Map<String, String>?, failure: TaskFailed) =
        Task(
            id,
            type,
            TaskStatus(if (failure.isWarning) Status.WARNING else Status.ERROR, failure.retryAfter),
            OffsetDateTime.now(),
            TaskError(arguments, failure.detail)
        )

    private fun completed(id: String, type: TaskType, completion: TaskCompleted) =
        Task(id, type, TaskStatus(Status.SUCCESSFUL, completion.retryAfter), OffsetDateTime.now())
}
